using System.Collections.Concurrent;
using System.Diagnostics;
using System.Text.Json;
using PocketMic.Core.Audio;
using PocketMic.Core.Server;

namespace PocketMic.Cli;

/// <summary>
/// Stands in for a sound card in automated tests. It pulls audio at the normal
/// speed and measures every 50 ms how much of it is the test tone. Like a real
/// device it plays only while it is active. It only measures. tests/e2e/checks.mjs decides whether the result is good.
/// </summary>
internal sealed class TestSink : IAudioOutput
{
    private const int Rate = 48000, Callback = 480, Block = 2400, BlocksPerRow = 20;
    private const double Tone = 1020;                     // Hz, sent by sender-cli

    private sealed record Measured(float[] Samples, long At, double Ppm, double LateMs, ReceiverState State, SessionInfo? Session);

    private readonly PlaybackPipeline _pipeline;
    private readonly Thread _thread;
    private readonly ConcurrentQueue<Measured> _finished = new();
    private int _rows;
    private volatile bool _stop, _active;

    public TestSink(PlaybackPipeline pipeline)
    {
        _pipeline = pipeline;
        pipeline.SetOutputRate(Rate);
        _thread = new Thread(Run) { IsBackground = true, Priority = ThreadPriority.Highest };
    }

    /// <summary>Has to be set before <see cref="Start"/>. The report includes its counters.</summary>
    public ReceiverServer? Server { get; set; }

    /// <summary>Notes the first request for sound and the first sound of each session.</summary>
    public EventTrace? Trace { get; set; }

    /// <summary>Imitates a slow sound card in a control measurement.</summary>
    public int StartDelayMs { get; set; }

    public string? DeviceId { get; set; }
    public bool Active { get => _active; set => _active = value; }
    public bool IsPlaying => _active;
    public double LatencyMs => 0;
    public string? Problem => null;
    public void Start() => _thread.Start();

    private void Run()
    {
        var block = new float[Block];
        int filled = 0;
        double late = 0;
        bool asked = false, heard = false;
        var clock = Stopwatch.StartNew();
        for (long callbacks = 0; !_stop;)
        {
            double wait = (double)callbacks * Callback / Rate - clock.Elapsed.TotalSeconds;
            if (wait > 0) { Thread.Sleep(1); continue; }
            late = Math.Max(late, -wait * 1000);
            var part = block.AsSpan(filled, Callback);
            if (_active) _pipeline.Read(part);
            else part.Clear();
            if (!_active) asked = heard = false;
            else if (!asked) { asked = true; Thread.Sleep(StartDelayMs); Trace?.Add("sink-asks"); }
            if (!heard && part.ContainsAnyExceptInRange(-0.001f, 0.001f)) { heard = true; Trace?.Add("sink-hears"); }
            callbacks++;
            if ((filled += Callback) < Block) continue;
            _finished.Enqueue(new Measured(block, DateTimeOffset.UtcNow.ToUnixTimeMilliseconds(), _pipeline.CorrectionPpm, late,
                Server!.State, Server.CurrentSession));
            (block, filled, late) = (new float[Block], 0, 0);
        }
    }

    /// <summary>One line of JSON for each complete second. No second is ever left out.</summary>
    public IEnumerable<string> TakeReports()
    {
        while (_finished.Count >= BlocksPerRow)
        {
            var blocks = new Measured[BlocksPerRow];
            for (int i = 0; i < blocks.Length; i++) _finished.TryDequeue(out blocks[i]!);
            // The state belongs to the end of this second, not to the later moment of printing.
            var (state, s) = (blocks[^1].State, blocks[^1].Session);
            yield return "STATS " + JsonSerializer.Serialize(new
            {
                n = _rows++,
                state = state.ToString(),
                rate = s?.SampleRate ?? 0,
                frames = s?.Frames ?? 0,
                missing = s?.MissingFrames ?? 0,
                depthMs = Math.Round(s?.Buffer.DepthMs ?? 0, 1),
                targetMs = Math.Round(s?.Buffer.TargetMs ?? 0, 1),
                underflows = s?.Buffer.Underflows ?? 0,
                droppedSamples = s?.Buffer.DroppedSamples ?? 0,
                rttMs = Math.Round(s?.RoundTripMs ?? 0, 2),
                ppm = Math.Round(blocks[^1].Ppm),
                lateMs = Math.Round(blocks.Max(b => b.LateMs), 1),     // how punctual this test program was
                memoryMb = Environment.WorkingSet / (1024 * 1024),
                blocks = blocks.Select(Describe),
            });
        }
    }

    private static object Describe(Measured m)
    {
        // The clock correction changes the pitch slightly. The tone must be exactly there.
        double tone = Tone * (1 + m.Ppm / 1e6);
        float peak = 0;
        foreach (float v in m.Samples) peak = Math.Max(peak, Math.Abs(v));
        return new
        {
            at = m.At,
            toneDb = Math.Round(AudioLevel.ToDb((float)ToneAnalyzer.Level(m.Samples, tone, Rate)), 2),
            peakDb = Math.Round(AudioLevel.ToDb(peak), 1),
            purity = Math.Round(ToneAnalyzer.Purity(m.Samples, tone, Rate), 4),
        };
    }

    public void Dispose()
    {
        _stop = true;
        if (_thread.IsAlive) _thread.Join(500);
    }
}
