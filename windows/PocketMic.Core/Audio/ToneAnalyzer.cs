namespace PocketMic.Core.Audio;

public static class ToneAnalyzer
{
    /// <summary>Amplitude of one frequency in the samples (Goertzel algorithm).</summary>
    public static double Level(ReadOnlySpan<float> samples, double frequency, int rate)
    {
        if (samples.IsEmpty) return 0;
        double w = 2 * Math.PI * frequency / rate, c = 2 * Math.Cos(w), a = 0, b = 0;
        foreach (float v in samples) (a, b) = (v + c * a - b, a);
        return Math.Sqrt(Math.Max(0, a * a + b * b - c * a * b)) * 2 / samples.Length;
    }

    /// <summary>How much of the sound is the tone, from 0 (none) to 1 (nothing else).</summary>
    public static double Purity(ReadOnlySpan<float> samples, double frequency, int rate)
    {
        double level = Level(samples, frequency, rate), power = 0;
        foreach (float v in samples) power += v * v;
        power /= Math.Max(1, samples.Length);
        return power < 1e-12 ? 0 : Math.Min(1, level * level / 2 / power);
    }
}
