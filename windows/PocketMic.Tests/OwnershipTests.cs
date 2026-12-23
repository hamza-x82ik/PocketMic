using PocketMic.Core.Audio;
using PocketMic.Core.Protocol;
using PocketMic.Core.Security;
using PocketMic.Core.Server;
using Xunit;

namespace PocketMic.Tests;

/// <summary>
/// Holds the server at chosen places, so that two connections meet in exactly the
/// wrong order every time instead of once in a thousand runs.
/// </summary>
public sealed class OwnershipTests : IAsyncDisposable
{
    private readonly TempFolder _folder = new();
    private readonly CancellationTokenSource _stop = new();
    private readonly PlaybackPipeline _pipeline = new();
    private readonly PairingManager _pairing = new(TimeProvider.System);
    private readonly ReceiverIdentity _identity;
    private readonly DeviceStore _devices;
    private readonly ReceiverServer _server;
    private readonly TcpTransport _tcp;
    private readonly Task _running;

    public OwnershipTests()
    {
        _identity = ReceiverIdentity.LoadOrCreate(_folder.Path);
        _devices = new DeviceStore(_folder.Path);
        _server = new ReceiverServer(_identity, _devices, _pairing, _pipeline, _ => { });
        _tcp = new TcpTransport(_server, _identity.Fingerprint, 0, _ => { });
        _running = _tcp.RunAsync(_stop.Token);
    }

    public async ValueTask DisposeAsync()
    {
        await _stop.CancelAsync();
        await _running;
        _folder.Dispose();
    }

    private static async Task Until(Func<bool> condition)
    {
        for (int i = 0; i < 500 && !condition(); i++) await Task.Delay(10);
        Assert.True(condition(), "timed out");
    }

    private async Task<Phone> Connect(string credential)
    {
        await Until(() => _tcp.Problem is null);
        var phone = await Phone.OpenAsync(_tcp.Port, _identity.Fingerprint);
        await phone.Send(MessageType.Hello, new HelloMessage(1, "p", "Test phone", new AuthInfo("credential", credential),
            "pcm16", 48000, 1, 10, false), MessageJson.Default.HelloMessage);
        return phone;
    }

    /// <summary>The next thread that reaches this place waits there until Release is called.</summary>
    private sealed class Barrier
    {
        private readonly TaskCompletionSource _reached = new(TaskCreationOptions.RunContinuationsAsynchronously);
        private readonly ManualResetEventSlim _release = new();
        private int _used;

        public Barrier(ReceiverServer server, string place) => server.TestPoint = at =>
        {
            if (at != place || Interlocked.Exchange(ref _used, 1) != 0) return;
            _reached.SetResult();
            _release.Wait(TimeSpan.FromSeconds(10));
        };

        public Task Reached => _reached.Task.WaitAsync(TimeSpan.FromSeconds(5));
        public void Release() => _release.Set();
    }

    private float[] Play()
    {
        var output = new float[480];
        _pipeline.Read(output);
        return output;
    }

    [Fact]
    public async Task An_older_greeting_cannot_silence_the_newer_connection()
    {
        string credential = _devices.Pair("p", "Phone");
        var barrier = new Barrier(_server, "admitted");
        await using var a = await Connect(credential);
        await barrier.Reached;                             // A is admitted and pauses
        await using var b = await Connect(credential);     // B replaces A
        await b.Expect(MessageType.Ready, MessageJson.Default.ReadyMessage);
        barrier.Release();                                 // A continues and is closed
        await Assert.ThrowsAnyAsync<IOException>(() => a.Expect(MessageType.Ready, MessageJson.Default.ReadyMessage));

        for (uint i = 0; i < 8; i++) await b.SendAudio(i, 480, 12345);
        await Until(() => _server.CurrentSession?.Frames == 8);
        Play();
        Assert.Equal(12345 / 32768f, Play()[^1], 3);       // the sound of B, not only the word Live
        Assert.Equal(ReceiverState.Live, _server.State);
    }

    [Fact]
    public async Task Forget_stops_a_phone_that_is_just_connecting()
    {
        string credential = _devices.Pair("p", "Phone");
        var barrier = new Barrier(_server, "validated");
        await using var phone = await Connect(credential);
        await barrier.Reached;                             // the credential was still valid here
        _server.ForgetDevice();
        barrier.Release();
        var error = await phone.Expect(MessageType.Error, MessageJson.Default.ErrorMessage);
        Assert.Equal("auth_failed", error.Code);
        Assert.Equal(ReceiverState.Waiting, _server.State);
    }

    [Fact]
    public async Task Forget_disconnects_even_if_the_file_cannot_be_deleted()
    {
        string credential = _devices.Pair("p", "Phone");
        await using var phone = await Connect(credential);
        await phone.Expect(MessageType.Ready, MessageJson.Default.ReadyMessage);
        for (uint i = 0; i < 8; i++) await phone.SendAudio(i, 480, 12345);
        await Until(() => _server.CurrentSession?.Frames == 8);
        using (new FileStream(Path.Combine(_folder.Path, "device.json"), FileMode.Open, FileAccess.Read, FileShare.Read))
        {
            try { _server.ForgetDevice(); }
            catch (IOException) { }
            Assert.Equal(0, Play().Max(Math.Abs));         // silent at once
            await Until(() => _server.State == ReceiverState.Waiting);
        }
        // What a restart would load:
        Assert.False(new DeviceStore(_folder.Path).IsValid("p", credential), "a restart brings the old phone back");
    }
}
