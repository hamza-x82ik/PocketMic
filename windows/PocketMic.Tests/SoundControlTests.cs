using System.Runtime.CompilerServices;
using PocketMic.Core.Audio;
using PocketMic.Core.Protocol;
using PocketMic.Core.Server;
using Xunit;

namespace PocketMic.Tests;

/// <summary>The test tone and a phone must never use the sound device at the same time.</summary>
public class SoundControlTests
{
    private const short Voice = 12345;
    private static readonly AudioDevice Speaker = new("speaker", "Speaker (Test)", "Test");
    private readonly PlaybackPipeline _pipeline = new();
    private readonly FakeOutput _output = new();
    private readonly SoundControl _sound;

    public SoundControlTests() => _sound = new SoundControl(_pipeline, _output);

    /// <summary>Records what the pipeline plays. Calls <paramref name="during"/> after a quarter of a second of tone.</summary>
    private sealed class FakeRecording(PlaybackPipeline pipeline, Action? during = null) : IRecording
    {
        public string Name => "Test recording";

        public async IAsyncEnumerable<float[]> CaptureAsync([EnumeratorCancellation] CancellationToken ct)
        {
            for (int i = 0; i < 250; i++)
            {
                if (i == 25) during?.Invoke();
                await Task.Yield();
                var block = new float[480];
                pipeline.Read(block);
                yield return block;
            }
        }

        public ValueTask DisposeAsync() => ValueTask.CompletedTask;
    }

    private Task<RoutingResult> RunTest(Action? during = null, AudioDevice? device = null, CancellationToken ct = default) =>
        RoutingTest.RunAsync(_sound, _output, device ?? Speaker, () => new FakeRecording(_pipeline, during), -20, ct);

    private static JitterBuffer Phone(short value = Voice)
    {
        var buffer = new JitterBuffer(48000, JitterOptions.WiFi);
        Speak(buffer, value);
        return buffer;
    }

    private static void Speak(JitterBuffer buffer, short value = Voice)
    {
        for (int i = 0; i < 8; i++) buffer.Write(AudioTests.Constant(480, value));
    }

    private float[] Play()
    {
        var output = new float[480];
        _pipeline.Read(output);
        return output;
    }

    private void AssertHears(short value)
    {
        Play();
        Assert.All(Play(), sample => Assert.Equal(value / 32768f, sample, 3));    // only the voice, no tone mixed in
        Assert.True(_output.Active);
    }

    private void AssertNobodyPlays()
    {
        Assert.False(_output.Active);
        Assert.Equal(0, Play().Max(Math.Abs));
    }

    [Fact]
    public async Task Test_passes_and_gives_the_device_back()
    {
        var result = await RunTest();
        Assert.True(result.Passed, result.Message);
        Assert.Equal(-20, result.LevelDb, 0.5);
        AssertNobodyPlays();
        Assert.True((await RunTest()).Passed);             // and it can run again
    }

    [Fact]
    public async Task Test_refuses_to_run_while_a_phone_is_connected()
    {
        _sound.BeginSession(Phone());
        var result = await RunTest();
        Assert.False(result.Passed);
        Assert.Contains("no phone is connected", result.Message);
        AssertHears(Voice);
    }

    [Fact]
    public async Task Phone_that_connects_during_the_test_wins()
    {
        var buffer = Phone();
        var result = await RunTest(during: () => _sound.BeginSession(buffer));
        Assert.False(result.Passed);
        Assert.Contains("the phone connected", result.Message);
        Speak(buffer);                                     // the pretend recording may have used up the first words
        AssertHears(Voice);                                // the end of the test did not switch the device off
        _sound.EndSession(buffer);
        AssertNobodyPlays();
    }

    [Fact]
    public async Task Phone_that_comes_and_goes_during_the_test_leaves_the_device_off()
    {
        var buffer = Phone();
        await RunTest(during: () => { _sound.BeginSession(buffer); _sound.EndSession(buffer); });
        AssertNobodyPlays();
    }

    [Fact]
    public async Task Another_device_ends_the_test_and_stays_selected()
    {
        var result = await RunTest(during: () => _sound.SelectDevice("other"));
        Assert.Contains("another output device", result.Message);
        Assert.Equal("other", _output.DeviceId);
        AssertNobodyPlays();
    }

    [Fact]
    public async Task Quit_ends_the_test_and_prevents_new_ones()
    {
        var result = await RunTest(during: _sound.Close);
        Assert.Contains("closed", result.Message);
        AssertNobodyPlays();
        Assert.Null(_sound.TryBeginTest());
    }

    [Fact]
    public void Phone_that_is_accepted_during_quit_does_not_open_the_device_again()
    {
        _sound.Close();
        _sound.BeginSession(Phone());
        AssertNobodyPlays();
    }

    [Fact]
    public async Task Cancelled_or_broken_test_gives_the_device_back()
    {
        using var cancel = new CancellationTokenSource();
        Assert.False((await RunTest(during: cancel.Cancel, ct: cancel.Token)).Passed);
        AssertNobodyPlays();

        var result = await RunTest(during: () => throw new InvalidOperationException());
        Assert.Contains("Recording failed", result.Message);
        AssertNobodyPlays();

        // An error that nobody expected is not hidden, but the device is free again.
        await Assert.ThrowsAsync<NotSupportedException>(() => RunTest(during: () => throw new NotSupportedException()));
        AssertNobodyPlays();
        Assert.True((await RunTest()).Passed);
    }

    [Fact]
    public async Task Test_only_accepts_the_selected_device()
    {
        var result = await RunTest(device: new AudioDevice("other", "Other", "Other"));
        Assert.False(result.Passed);
        Assert.Equal("speaker", _output.DeviceId);
        AssertNobodyPlays();
    }

    [Fact]
    public async Task Broken_device_is_named_as_the_reason()
    {
        var output = new FakeOutput { Broken = true };
        var result = await RoutingTest.RunAsync(new SoundControl(_pipeline, output), output, Speaker,
            () => new FakeRecording(_pipeline), -20, TestContext.Current.CancellationToken);
        Assert.Equal("The device is broken.", result.Message);
        Assert.False(output.Active);
    }

    [Fact]
    public void Only_one_test_at_a_time_and_an_old_one_has_no_power()
    {
        var first = _sound.TryBeginTest()!;
        Assert.Null(_sound.TryBeginTest());
        _sound.BeginSession(Phone());
        Assert.False(first.PlayTone(1000, -20, 2));
        first.Dispose();
        AssertHears(Voice);
    }

    [Fact]
    public void Old_session_cannot_end_the_new_one()
    {
        var old = Phone(1000);
        _sound.BeginSession(old);
        _sound.BeginSession(Phone());
        _sound.EndSession(old);
        AssertHears(Voice);
    }

    /// <summary>The complete receiver with a real connection. Only the phone and the sound card are not real.</summary>
    [Fact]
    public async Task Real_connection_interrupts_the_test_in_the_complete_receiver()
    {
        using var folder = new TempFolder();
        var output = new FakeOutput();
        using (var host = new ReceiverHost(folder.Path, 0, _ => output))
        {
            Assert.Throws<ReceiverBusyException>(() => new ReceiverHost(folder.Path, 0, _ => new FakeOutput()));
            host.SaveSettings(host.Settings with { OutputDeviceId = "speaker" });
            host.Start();
            for (int i = 0; i < 300 && host.WiFi.Problem is not null; i++) await Task.Delay(10, TestContext.Current.CancellationToken);

            Phone? phone = null;
            var connected = new TaskCompletionSource();
            var test = RoutingTest.RunAsync(host.Sound, output, Speaker,
                () => new FakeRecording(host.Pipeline, () => connected.Task.Wait(5000)), -20, TestContext.Current.CancellationToken);
            phone = await Tests.Phone.OpenAsync(host.WiFi.Port, host.Identity.Fingerprint);
            await phone.Send(MessageType.Hello, new HelloMessage(1, "p", "Test phone",
                new AuthInfo("token", host.OpenPairing().Offer.Token), "pcm16", 48000, 1, 10, false), MessageJson.Default.HelloMessage);
            await phone.Expect(MessageType.Ready, MessageJson.Default.ReadyMessage);
            connected.SetResult();

            var result = await test;
            Assert.False(result.Passed);
            Assert.Contains("the phone connected", result.Message);
            Assert.True(output.Active);
            Assert.Equal("speaker", output.DeviceId);
            await phone.DisposeAsync();
            for (int i = 0; i < 500 && output.Active; i++) await Task.Delay(10, TestContext.Current.CancellationToken);
            Assert.False(output.Active);
        }
        Assert.True(output.Disposed);
        new ReceiverHost(folder.Path, 0, _ => new FakeOutput()).Dispose();     // the folder is free again
    }
}
