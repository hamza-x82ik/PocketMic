using System.Runtime.CompilerServices;
using System.Runtime.InteropServices;
using NAudio.CoreAudioApi;
using NAudio.Wave;

namespace PocketMic.Core.Audio;

public sealed record RoutingResult(bool Passed, string RecordedFrom, double LevelDb, double Purity, string Message)
{
    internal static RoutingResult Failed(string message, string from = "") => new(false, from, -100, 0, message);
}

/// <summary>A device to record from. Delivers mono samples at 48 kHz until it is cancelled.</summary>
internal interface IRecording : IAsyncDisposable
{
    string Name { get; }
    IAsyncEnumerable<float[]> CaptureAsync(CancellationToken ct);
}

/// <summary>
/// Plays a quiet two-second tone into the selected device and records it on the
/// other side. With VB-CABLE it records from "CABLE Output", exactly like a
/// voice app does, so a pass proves the whole Windows path without the phone.
/// It only runs while no phone is connected. The recording stays in memory and
/// is thrown away.
/// </summary>
public static class RoutingTest
{
    private const double Frequency = 1000, LevelDb = -20;

    /// <summary>Tests the device that is selected as output at this moment. Never throws because of a device.</summary>
    public static Task<RoutingResult> RunAsync(
        SoundControl sound, IAudioOutput output, AudioDevice target, double levelDb = LevelDb, CancellationToken ct = default) =>
        RunAsync(sound, output, target, () => WindowsRecording.Open(target), levelDb, ct);

    internal static async Task<RoutingResult> RunAsync(
        SoundControl sound, IAudioOutput output, AudioDevice target, Func<IRecording> openRecording, double levelDb, CancellationToken ct)
    {
        if (output.DeviceId != target.Id) return RoutingResult.Failed("This device is not the selected output device.");
        using var lease = sound.TryBeginTest();
        if (lease is null) return RoutingResult.Failed("The test only runs while no phone is connected. Press Stop on the phone first.");
        string name = "";
        using var cancelled = CancellationTokenSource.CreateLinkedTokenSource(ct, lease.Interrupted);
        try
        {
            await using var recording = openRecording();
            name = recording.Name;
            for (int i = 0; i < 30 && !output.IsPlaying; i++) await Task.Delay(100, cancelled.Token).ConfigureAwait(false);
            if (!output.IsPlaying) return RoutingResult.Failed(output.Problem ?? "The output device did not start.");

            var samples = new List<float>(48000 * 4);
            using var limit = CancellationTokenSource.CreateLinkedTokenSource(cancelled.Token);
            limit.CancelAfter(TimeSpan.FromSeconds(3));
            if (lease.PlayTone(Frequency, levelDb, 2))
            {
                try
                {
                    await foreach (var part in recording.CaptureAsync(limit.Token).ConfigureAwait(false)) samples.AddRange(part);
                }
                catch (OperationCanceledException) when (!cancelled.IsCancellationRequested) { }   // the three seconds are over
            }
            // A recording that was cut short must never be judged, not even as a failure of the cable.
            cancelled.Token.ThrowIfCancellationRequested();
            return Judge(CollectionsMarshal.AsSpan(samples), name, levelDb);
        }
        catch (OperationCanceledException)
        {
            return RoutingResult.Failed(lease.Reason ?? "The test was cancelled.", name);
        }
        catch (RecordingUnavailableException e)
        {
            return RoutingResult.Failed(e.Message);
        }
        catch (Exception e) when (e is COMException or InvalidOperationException or UnauthorizedAccessException or ArgumentException or InvalidCastException)
        {
            return RoutingResult.Failed($"Recording failed (0x{e.HResult:X8}). Check Windows microphone privacy settings.", name);
        }
    }

    internal static RoutingResult Judge(ReadOnlySpan<float> all, string from, double levelDb)
    {
        // Judge the best full second, because the recording starts and ends with silence.
        double best = 0, purity = 0;
        for (int start = 0; start + 48000 <= all.Length; start += 4800)
        {
            var second = all.Slice(start, 48000);
            double level = ToneAnalyzer.Level(second, Frequency, 48000);
            if (level > best) (best, purity) = (level, ToneAnalyzer.Purity(second, Frequency, 48000));
        }
        double db = AudioLevel.ToDb((float)best);
        bool passed = db > levelDb - 12 && purity > 0.95;
        string message = passed ? "The test tone arrived clearly."
            : best < 1e-4 ? "Nothing was recorded. Check that the device is not muted and its volume is up."
            : "The tone arrived, but it was quiet or distorted. Check the device volume and close other sound programs.";
        return new RoutingResult(passed, from, db, purity, message);
    }
}

/// <summary>The message explains to the user which recording device is missing.</summary>
internal sealed class RecordingUnavailableException(string message) : Exception(message);

/// <summary>
/// Records from the other side of a virtual cable. For any other device it listens
/// to what Windows sends to it (loopback).
/// </summary>
internal sealed class WindowsRecording : IRecording
{
    private readonly MMDeviceEnumerator _enumerator = new();
    private readonly MMDevice _source;
    private readonly WasapiRecorder _recorder;

    private WindowsRecording(string id, bool loopback)
    {
        try
        {
            _source = _enumerator.GetDevice(id);
            Name = _source.FriendlyName + (loopback ? " (loopback)" : "");
            var builder = new WasapiRecorderBuilder().WithDevice(_source).WithSharedMode()
                .WithFormat(WaveFormat.CreateIeeeFloatWaveFormat(48000, 1));
            _recorder = (loopback ? builder.WithLoopbackCapture() : builder).Build();
        }
        catch
        {
            _source?.Dispose();
            _enumerator.Dispose();
            throw;
        }
    }

    public string Name { get; }

    public static WindowsRecording Open(AudioDevice target)
    {
        if (!target.IsVirtualCable) return new WindowsRecording(target.Id, loopback: true);
        var side = DeviceChoice.RecordingSide(target, AudioDevices.Recording());
        return side.Device is { } device
            ? new WindowsRecording(device.Id, loopback: false)
            : throw new RecordingUnavailableException(side.Problem!);
    }

    public async IAsyncEnumerable<float[]> CaptureAsync([EnumeratorCancellation] CancellationToken ct)
    {
        await foreach (var buffer in _recorder.CaptureAsync(ct).ConfigureAwait(false))
            yield return MemoryMarshal.Cast<byte, float>(buffer.Data.Span).ToArray();
    }

    public async ValueTask DisposeAsync()
    {
        await _recorder.DisposeAsync().ConfigureAwait(false);
        _source.Dispose();
        _enumerator.Dispose();
    }
}
