using System.Runtime.InteropServices;
using NAudio.CoreAudioApi;
using NAudio.Wave;

namespace PocketMic.Core.Audio;

public sealed record RoutingResult(bool Passed, string RecordedFrom, double LevelDb, double Purity, string Message);

/// <summary>
/// Plays a quiet two-second tone into the selected device and records it on the
/// other side. With VB-CABLE it records from "CABLE Output", exactly like a
/// voice app does, so a pass proves the whole Windows path without the phone.
/// The recording stays in memory and is thrown away.
/// </summary>
public static class RoutingTest
{
    private const double Frequency = 1000, LevelDb = -20;

    public static async Task<RoutingResult> RunAsync(
        AudioOutput output, PlaybackPipeline pipeline, AudioDevice target, double levelDb = LevelDb, CancellationToken ct = default)
    {
        using var enumerator = new MMDeviceEnumerator();
        var cableOutputs = target.IsVirtualCable
            ? AudioDevices.Recording().Where(d => d.Name.StartsWith("CABLE Output", StringComparison.OrdinalIgnoreCase)).ToList()
            : [];
        if (target.IsVirtualCable && cableOutputs.Count == 0)
            return new RoutingResult(false, "", -100, 0,
                "CABLE Output is missing or disabled. Enable it under Windows sound settings, recording devices.");

        // For any other device, listen to what Windows sends to it (loopback).
        bool loopback = !target.IsVirtualCable;
        using var source = enumerator.GetDevice(loopback ? target.Id : cableOutputs[0].Id);
        var builder = new WasapiRecorderBuilder().WithDevice(source).WithSharedMode()
            .WithFormat(WaveFormat.CreateIeeeFloatWaveFormat(48000, 1));
        if (loopback) builder = builder.WithLoopbackCapture();

        var samples = new List<float>(48000 * 4);
        await using var recorder = builder.Build();
        bool wasActive = output.Active;
        output.DeviceId = target.Id;
        output.Active = true;
        try
        {
            for (int i = 0; i < 30 && !output.IsPlaying; i++) await Task.Delay(100, ct).ConfigureAwait(false);
            if (!output.IsPlaying)
                return new RoutingResult(false, "", -100, 0, output.Problem ?? "The output device did not start.");

            using var limit = CancellationTokenSource.CreateLinkedTokenSource(ct);
            limit.CancelAfter(TimeSpan.FromSeconds(3));
            pipeline.PlayTone(Frequency, levelDb, 2);
            try
            {
                await foreach (var buffer in recorder.CaptureAsync(limit.Token).ConfigureAwait(false))
                    samples.AddRange(MemoryMarshal.Cast<byte, float>(buffer.Data.ToArray()));
            }
            catch (OperationCanceledException) when (!ct.IsCancellationRequested) { }
        }
        catch (Exception e) when (e is COMException or InvalidOperationException or UnauthorizedAccessException)
        {
            return new RoutingResult(false, source.FriendlyName, -100, 0,
                $"Recording failed (0x{e.HResult:X8}). Check Windows microphone privacy settings.");
        }
        finally
        {
            output.Active = wasActive;
        }

        // Judge the best full second, because the recording starts and ends with silence.
        double best = 0, purity = 0;
        var all = CollectionsMarshal.AsSpan(samples);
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
        return new RoutingResult(passed, source.FriendlyName + (loopback ? " (loopback)" : ""), db, purity, message);
    }
}
