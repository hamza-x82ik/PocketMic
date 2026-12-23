using System.Runtime.InteropServices;
using System.Runtime.Intrinsics;

namespace PocketMic.Core.Audio;

public delegate void SampleSource(Span<float> buffer);

/// <summary>
/// Converts between sample rates with a windowed-sinc filter. The ratio may be
/// nudged while running: the phone and the laptop have separate clocks, and
/// without this correction the delay would slowly grow or the audio would run dry.
/// </summary>
public sealed class Resampler
{
    private const int HalfTaps = 16, Taps = HalfTaps * 2, Phases = 256;

    private readonly float[] _table = new float[(Phases + 1) * Taps];
    private readonly double _baseStep;
    private float[] _input = new float[4096];
    private int _available;
    private double _position;                  // where the next output sample lies in _input

    public Resampler(int inputRate, int outputRate)
    {
        _baseStep = (double)inputRate / outputRate;
        // When the output rate is lower, the filter must also remove what no longer fits.
        double cutoff = Math.Min(1.0, (double)outputRate / inputRate) * 0.95;
        for (int p = 0; p <= Phases; p++)
        {
            double sum = 0;
            for (int t = 0; t < Taps; t++)
            {
                double x = t - (HalfTaps - 1) - (double)p / Phases;
                double sinc = x == 0 ? cutoff : Math.Sin(Math.PI * cutoff * x) / (Math.PI * x);
                double w = Math.Abs(x) >= HalfTaps ? 0
                    : 0.42 + 0.5 * Math.Cos(Math.PI * x / HalfTaps) + 0.08 * Math.Cos(2 * Math.PI * x / HalfTaps);
                sum += _table[p * Taps + t] = (float)(sinc * w);
            }
            for (int t = 0; t < Taps; t++) _table[p * Taps + t] /= (float)sum;   // exact unity gain
        }
        _available = HalfTaps;                 // start with a little silence before the first sample
    }

    /// <summary>Forgets all sound from before and starts with silence again.</summary>
    public void Reset()
    {
        Array.Clear(_input);
        _available = HalfTaps;
        _position = 0;
    }

    /// <summary>Relative speed correction, for example 0.001 plays 0.1 % faster.</summary>
    public double Correction { get; set; }

    public void Read(Span<float> output, SampleSource source)
    {
        double step = _baseStep * (1 + Correction);
        int needed = (int)(_position + step * output.Length) + Taps + 1;
        if (needed > _input.Length) Array.Resize(ref _input, needed * 2);
        if (needed > _available)
        {
            source(_input.AsSpan(_available, needed - _available));
            _available = needed;
        }

        ref float input = ref MemoryMarshal.GetArrayDataReference(_input);
        ref float table = ref MemoryMarshal.GetArrayDataReference(_table);
        double position = _position;
        for (int i = 0; i < output.Length; i++)
        {
            int index = (int)position;
            double phase = (position - index) * Phases;
            int p = (int)phase;
            var blend = Vector256.Create((float)(phase - p));
            // Each step multiplies 8 samples with 8 filter values. The filter is blended
            // between the two nearest table rows. "needed" above keeps all reads in range.
            nuint row = (nuint)(p * Taps);
            var sum = Vector256<float>.Zero;
            for (nuint t = 0; t < Taps; t += 8)
            {
                var a = Vector256.LoadUnsafe(ref table, row + t);
                var b = Vector256.LoadUnsafe(ref table, row + Taps + t);
                sum += Vector256.LoadUnsafe(ref input, (nuint)index + t) * (a + (b - a) * blend);
            }
            output[i] = Vector256.Sum(sum);
            position += step;
        }
        _position = position;

        int used = (int)_position;
        _input.AsSpan(used, _available - used).CopyTo(_input);
        _available -= used;
        _position -= used;
    }
}
