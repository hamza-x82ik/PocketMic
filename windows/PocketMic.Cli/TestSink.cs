using System.Diagnostics;
using System.Text.Json;
using PocketMic.Core.Audio;
using PocketMic.Core.Server;

namespace PocketMic.Cli;

/// <summary>
/// Stands in for a sound card in automated tests. It pulls audio at the normal
/// speed and measures how much of it is the 1 kHz test tone.
/// </summary>
internal sealed class TestSink : IDisposable
{
    private const int Rate = 48000, Block = 480;
    private readonly PlaybackPipeline _pipeline;
    private readonly Thread _thread;
    private readonly Lock _lock = new();
    private readonly float[] _second = new float[Rate];
    private int _position;
    private volatile bool _stop;

    public TestSink(PlaybackPipeline pipeline)
    {
        _pipeline = pipeline;
        pipeline.SetOutputRate(Rate);
        _thread = new Thread(Run) { IsBackground = true, Priority = ThreadPriority.Highest };
        _thread.Start();
    }

    private void Run()
    {
        var block = new float[Block];
        var clock = Stopwatch.StartNew();
        for (long blocks = 0; !_stop;)
        {
            if (clock.Elapsed.TotalSeconds * Rate / Block < blocks) { Thread.Sleep(1); continue; }
            _pipeline.Read(block);
            blocks++;
            lock (_lock)
            {
                block.CopyTo(_second, _position);
                _position = (_position + Block) % Rate;
            }
        }
    }

    /// <summary>One line of JSON about the last second.</summary>
    public string Report(SessionInfo s, double time)
    {
        var copy = new float[Rate];
        lock (_lock)
        {
            // Put the ring in time order, or the seam would look like distortion.
            _second.AsSpan(_position).CopyTo(copy);
            _second.AsSpan(0, _position).CopyTo(copy.AsSpan(Rate - _position));
        }
        // The clock correction changes the pitch slightly. The tone must be exactly there.
        double correction = _pipeline.CorrectionPpm, tone = 1000 * (1 + correction / 1e6);
        float peak = 0;
        foreach (float v in copy) peak = Math.Max(peak, Math.Abs(v));
        return "STATS " + JsonSerializer.Serialize(new
        {
            t = Math.Round(time, 1),
            toneDb = Math.Round(AudioLevel.ToDb((float)ToneAnalyzer.Level(copy.AsSpan(Rate - Rate / 20), tone, Rate)), 1),
            peakDb = Math.Round(AudioLevel.ToDb(peak), 1),
            purity = Math.Round(ToneAnalyzer.WorstPurity(copy, tone, Rate), 4),
            frames = s.Frames,
            missing = s.MissingFrames,
            depthMs = Math.Round(s.Buffer.DepthMs, 1),
            targetMs = Math.Round(s.Buffer.TargetMs, 1),
            underflows = s.Buffer.Underflows,
            droppedSamples = s.Buffer.DroppedSamples,
            rttMs = Math.Round(s.RoundTripMs, 2),
            ppm = Math.Round(correction),
            memoryMb = Environment.WorkingSet / (1024 * 1024),
        });
    }

    public void Dispose()
    {
        _stop = true;
        _thread.Join(500);
    }
}
