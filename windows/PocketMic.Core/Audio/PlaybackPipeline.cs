namespace PocketMic.Core.Audio;

/// <summary>Peak and average level of the most recent block, from 0 to 1.</summary>
public readonly record struct AudioLevel(float Peak, float Rms, bool Clipped)
{
    public static double ToDb(float value) => value <= 1e-5f ? -100 : 20 * Math.Log10(value);
}

/// <summary>
/// Everything between the network and the sound device: jitter buffer, sample
/// rate conversion with clock-drift correction, gain, limiter and level meter.
/// The sound device pulls from it. It never blocks and never throws.
/// </summary>
public sealed class PlaybackPipeline
{
    private const double MaxCorrection = 0.005;    // 0.5 %, too small to hear

    private readonly Lock _levelLock = new(), _streamLock = new();
    private volatile Stream? _stream;
    private float _gain = 1;
    private AudioLevel _level;
    private Tone? _tone;

    private sealed class Tone(double frequency, float amplitude, double seconds)
    {
        private double _phase, _elapsed;

        /// <summary>Returns false when the tone has finished.</summary>
        public bool Fill(Span<float> output, int rate)
        {
            for (int i = 0; i < output.Length; i++)
            {
                // Fade in and out over 10 ms so that the tone does not click.
                double edge = Math.Clamp(Math.Min(_elapsed, seconds - _elapsed) / 0.01, 0, 1);
                output[i] = _elapsed >= seconds ? 0 : (float)(amplitude * edge * Math.Sin(_phase));
                _phase += 2 * Math.PI * frequency / rate;
                _elapsed += 1.0 / rate;
            }
            return _elapsed < seconds;
        }
    }

    /// <summary>Plays a synthetic test tone instead of the phone. Used by the self-test.</summary>
    public void PlayTone(double frequency = 1000, double levelDb = -20, double seconds = 2) =>
        _tone = new Tone(frequency, (float)Math.Pow(10, levelDb / 20), seconds);

    /// <summary>Takes effect with the next block for the sound device.</summary>
    public void StopTone() => _tone = null;

    private sealed record Stream(JitterBuffer Buffer, Resampler Resampler, int OutputRate)
    {
        public double SmoothedError;
        public int SeenResets;
    }

    public float GainDb
    {
        get => (float)(20 * Math.Log10(_gain));
        set => _gain = (float)Math.Pow(10, Math.Clamp(value, -20f, 30f) / 20);
    }

    /// <summary>Set by the sound device before it starts pulling.</summary>
    public int OutputRate { get; private set; } = 48000;

    public void SetOutputRate(int rate)
    {
        lock (_streamLock)
        {
            OutputRate = rate;
            if (_stream is { } s) _stream = Create(s.Buffer);
        }
    }

    public void Attach(JitterBuffer buffer)
    {
        lock (_streamLock) _stream = Create(buffer);
    }

    private Stream Create(JitterBuffer buffer) =>
        new(buffer, new Resampler(buffer.SampleRate, OutputRate), OutputRate);

    /// <summary>Only detaches if this buffer is still the active one.</summary>
    public void Detach(JitterBuffer buffer)
    {
        lock (_streamLock)
            if (_stream?.Buffer == buffer) _stream = null;
    }

    /// <summary>Current clock correction in parts per million.</summary>
    public double CorrectionPpm => (_stream?.Resampler.Correction ?? 0) * 1e6;

    public void Read(Span<float> output)
    {
        if (Volatile.Read(ref _tone) is { } tone)
        {
            if (!tone.Fill(output, OutputRate)) Interlocked.CompareExchange(ref _tone, null, tone);
            ApplyGainAndMeasure(output, 1);    // the tone has a known level, so no gain
            return;
        }
        var s = _stream;
        if (s is null)
        {
            output.Clear();
        }
        else
        {
            // The resampler still holds the last samples. After a mute they must not be heard either.
            // Only this thread uses the resampler, so nobody has to wait for anybody.
            int resets = s.Buffer.Resets;
            if (resets != s.SeenResets)
            {
                s.Resampler.Reset();
                s.SeenResets = resets;
            }
            if (s.Buffer.DepthError is { } error)
            {
                // Follow the average depth, not every small jump (about 2 s smoothing).
                double seconds = (double)output.Length / s.OutputRate;
                s.SmoothedError += (error - s.SmoothedError) * Math.Min(1, seconds / 2);
                s.Resampler.Correction = Math.Clamp(
                    s.SmoothedError / s.Buffer.SampleRate * 0.1, -MaxCorrection, MaxCorrection);
            }
            s.Resampler.Read(output, s.Buffer.Read);
        }
        ApplyGainAndMeasure(output, _gain);
    }

    /// <summary>Loudest level since the last call.</summary>
    public AudioLevel TakeLevel()
    {
        lock (_levelLock)
        {
            var level = _level;
            _level = default;
            return level;
        }
    }

    private void ApplyGainAndMeasure(Span<float> samples, float gain)
    {
        float peak = 0, sum = 0;
        bool clipped = false;
        for (int i = 0; i < samples.Length; i++)
        {
            float v = samples[i] * gain;
            if (Math.Abs(v) >= 1f) clipped = true;
            samples[i] = v = SoftLimit(v);
            peak = Math.Max(peak, Math.Abs(v));
            sum += v * v;
        }
        float rms = samples.Length == 0 ? 0 : MathF.Sqrt(sum / samples.Length);
        lock (_levelLock)
            _level = new AudioLevel(Math.Max(_level.Peak, peak), Math.Max(_level.Rms, rms), _level.Clipped || clipped);
    }

    /// <summary>Leaves normal levels untouched and bends loud peaks so they stay below 1.</summary>
    internal static float SoftLimit(float v)
    {
        const float knee = 0.8f;
        float a = Math.Abs(v);
        if (a <= knee) return v;
        return MathF.CopySign(knee + (1 - knee) * MathF.Tanh((a - knee) / (1 - knee)), v);
    }
}
