using System.Buffers.Binary;
using PocketMic.Core.Audio;
using Xunit;

namespace PocketMic.Tests;

/// <summary>
/// Follows a tone from the network side to the sound device without any real
/// clock: one step is exactly 10 ms. A slow test computer cannot change the result.
/// </summary>
public class ContinuityTests
{
    private const int Step = 480;                          // 10 ms at 48 kHz, one call of the sound device

    // 10 ms hold 10.2 waves, so a lost frame leaves a jump. With 1000 Hz it would fit seamlessly.
    private const double Tone = 1020;

    // This tone at -20 dB changes by at most 0.0134 from one sample to the next.
    private const float MaxJump = 0.0138f;

    /// <summary>Plays `steps` times 10 ms. `arriving` tells how many frames the network delivers before each step.</summary>
    private static (float[] Output, JitterBuffer Buffer) Play(int rate, int steps, Func<int, IEnumerable<int>> arriving)
    {
        var pipeline = new PlaybackPipeline();
        var buffer = new JitterBuffer(rate, JitterOptions.WiFi);
        pipeline.Attach(buffer);
        var output = new float[steps * Step];
        var pcm = new byte[rate / 100 * 2];
        for (int step = 0; step < steps; step++)
        {
            foreach (int frame in arriving(step))
            {
                for (int i = 0; i < rate / 100; i++)
                    BinaryPrimitives.WriteInt16LittleEndian(pcm.AsSpan(i * 2),
                        (short)Math.Round(3276.8 * Math.Sin(2 * Math.PI * Tone * ((long)frame * rate / 100 + i) / rate)));
                buffer.Write(pcm);
            }
            pipeline.Read(output.AsSpan(step * Step, Step));
        }
        return (output, buffer);
    }

    private static int Jumps(ReadOnlySpan<float> samples)
    {
        int count = 0;
        for (int i = 1; i < samples.Length; i++)
            if (Math.Abs(samples[i] - samples[i - 1]) > MaxJump) count++;
        return count;
    }

    private static int DisturbedBlocks(ReadOnlySpan<float> samples)
    {
        int count = 0;
        for (int i = 0; i + 2400 <= samples.Length; i += 2400)
        {
            var block = samples.Slice(i, 2400);
            if (ToneAnalyzer.Purity(block, Tone, 48000) < 0.99
                || Math.Abs(AudioLevel.ToDb((float)ToneAnalyzer.Level(block, Tone, 48000)) + 20) > 0.5) count++;
        }
        return count;
    }

    [Theory]
    [InlineData(48000), InlineData(44100), InlineData(16000)]
    public void Uneven_delivery_reaches_the_sound_device_without_a_single_jump(int rate)
    {
        // Frames arrive in the pattern 3, 0, 0, 2, 0: up to 30 ms late, but none is lost.
        int[] pattern = [3, 0, 0, 2, 0];
        int next = 0;
        var (output, buffer) = Play(rate, 1000, step =>
        {
            int count = pattern[step % 5] + (step == 0 ? 2 : 0);
            next += count;
            return Enumerable.Range(next - count, count);
        });
        Assert.Equal(0, buffer.Stats.Underflows);
        Assert.Equal(0, buffer.Stats.DroppedSamples);
        var steady = output.AsSpan(48000 / 10);            // after the fade-in
        Assert.Equal(0, Jumps(steady));
        Assert.Equal(0, DisturbedBlocks(steady));
    }

    [Theory]
    [InlineData(1, 2)]                                     // one lost frame: a short click, no silence
    [InlineData(8, 6)]                                     // 80 ms lost: silence, then it continues
    public void Lost_frames_disturb_only_a_bounded_time(int lost, int maxDisturbedBlocks)
    {
        var (output, buffer) = Play(48000, 600, step =>
            step == 0 ? Enumerable.Range(0, 5) : step >= 300 && step < 300 + lost ? [] : [step + 4]);
        Assert.Equal(0, DisturbedBlocks(output.AsSpan(4800, 280 * Step - 4800)));
        int disturbed = DisturbedBlocks(output.AsSpan(280 * Step, 60 * Step));
        Assert.InRange(disturbed, 1, maxDisturbedBlocks);
        Assert.Equal(0, DisturbedBlocks(output.AsSpan(360 * Step)));
        Assert.Equal(0, Jumps(output.AsSpan(360 * Step)));
        Assert.InRange(buffer.Stats.Underflows, 0, 1);
    }

    /// <summary>The measuring itself must be able to fail.</summary>
    [Fact]
    public void A_missing_sample_is_noticed()
    {
        var tone = new float[4800];
        for (int i = 0; i < tone.Length; i++) tone[i] = (float)(0.1 * Math.Sin(2 * Math.PI * Tone * i / 48000));
        Assert.Equal(0, Jumps(tone));
        tone.AsSpan(1013).CopyTo(tone.AsSpan(1012 - 11));  // 12 samples cut out
        Assert.True(Jumps(tone) > 0);
        Assert.True(DisturbedBlocks(new float[4800]) == 2);
    }
}
