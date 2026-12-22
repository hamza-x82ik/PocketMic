using System.Buffers.Binary;
using PocketMic.Core.Audio;
using Xunit;

namespace PocketMic.Tests;

public class AudioTests
{
    internal static byte[] Constant(int samples, short value)
    {
        var bytes = new byte[samples * 2];
        for (int i = 0; i < samples; i++) BinaryPrimitives.WriteInt16LittleEndian(bytes.AsSpan(i * 2), value);
        return bytes;
    }


    [Fact]
    public void Buffer_waits_for_40_ms_before_playing()
    {
        var buffer = new JitterBuffer(48000, JitterOptions.WiFi);
        var output = new float[480];
        for (int i = 0; i < 3; i++) buffer.Write(Constant(480, 16384));
        buffer.Read(output);
        Assert.All(output, v => Assert.Equal(0, v));
        buffer.Write(Constant(480, 16384));
        buffer.Read(output);
        Assert.Equal(0.5f, output[^1], 3);
        Assert.Equal(30, buffer.Stats.DepthMs, 1);
        Assert.Equal(0, buffer.Stats.Underflows);
    }

    [Fact]
    public void Buffer_never_exceeds_cap_and_keeps_newest_audio()
    {
        var buffer = new JitterBuffer(48000, JitterOptions.WiFi);
        for (short i = 1; i <= 100; i++)
        {
            buffer.Write(Constant(480, (short)(i * 100)));
            Assert.InRange(buffer.Stats.DepthMs, 0, 100);
        }
        Assert.True(buffer.Stats.DroppedSamples > 0);
        var output = new float[480];
        float last = 0;
        while (buffer.Stats.DepthMs > 0) { buffer.Read(output); last = output[^1]; }
        Assert.Equal(10000 / 32768f, last, 3);
    }

    [Fact]
    public void Running_dry_gives_silence_then_holds_back_more()
    {
        var buffer = new JitterBuffer(48000, JitterOptions.WiFi);
        for (int i = 0; i < 4; i++) buffer.Write(Constant(480, 16384));
        var output = new float[480 * 5];
        buffer.Read(output);
        Assert.Equal(0, output[^1], 3);
        Assert.Equal(1, buffer.Stats.Underflows);
        Assert.Equal(50, buffer.Stats.TargetMs, 1);
        for (int i = 0; i < 20; i++)
        {
            for (int k = 0; k < 10; k++) buffer.Write(Constant(480, 1));
            buffer.Read(new float[480 * 12]);
        }
        Assert.Equal(80, buffer.Stats.TargetMs, 1);
    }

    [Fact]
    public void Mute_discards_queue_and_late_frames_without_counting_an_underflow()
    {
        var buffer = new JitterBuffer(48000, JitterOptions.WiFi);
        for (int i = 0; i < 8; i++) buffer.Write(Constant(480, 16384));
        buffer.Read(new float[480]);
        buffer.SetMuted(true);
        buffer.Write(Constant(480, 16384));
        var output = new float[960];
        buffer.Read(output);
        Assert.Equal(0, buffer.Stats.DepthMs);
        Assert.True(Math.Abs(output[^1]) < 0.001);
        Assert.Equal(0, buffer.Stats.Underflows);
        buffer.SetMuted(false);
        for (int i = 0; i < 4; i++) buffer.Write(Constant(480, 8192));
        buffer.Read(output);
        Assert.Equal(0.25f, output[^1], 3);
    }

    [Theory]
    [InlineData(48000, 48000), InlineData(48000, 44100), InlineData(44100, 48000), InlineData(16000, 48000), InlineData(48000, 96000)]
    public void Resampler_keeps_tone_level_and_adds_little_noise(int from, int to)
    {
        var resampler = new Resampler(from, to);
        double phase = 0;
        void Source(Span<float> b)
        {
            for (int i = 0; i < b.Length; i++) { b[i] = (float)(0.5 * Math.Sin(phase)); phase += 2 * Math.PI * 1000 / from; }
        }
        var output = new float[to];
        for (int i = 0; i < output.Length; i += to / 100) resampler.Read(output.AsSpan(i, to / 100), Source);
        var steady = output.AsSpan(to / 10, to / 2);
        double tone = ToneAnalyzer.Level(steady, 1000, to);
        Assert.Equal(0.5, tone, 2);
        double power = 0;
        foreach (float v in steady) power += v * v;
        double noise = Math.Max(1e-12, power / steady.Length - tone * tone / 2);
        double snr = 10 * Math.Log10(tone * tone / 2 / noise);
        Assert.True(snr > 55, $"SNR {snr:F1} dB");
    }

    [Fact]
    public void Block_purity_accepts_clock_correction_but_not_a_click()
    {
        // 1000.6 Hz is a 1 kHz tone played 0.06 % faster, which nobody can hear.
        var tone = new float[48000];
        for (int i = 0; i < tone.Length; i++) tone[i] = (float)(0.1 * Math.Sin(2 * Math.PI * 1000.6 * i / 48000));
        Assert.True(ToneAnalyzer.Purity(tone, 1000, 48000) < 0.5);
        Assert.True(ToneAnalyzer.WorstPurity(tone, 1000.6, 48000) > 0.999);

        tone.AsSpan(20000, 96).Clear();                    // 2 ms of missing sound
        Assert.True(ToneAnalyzer.WorstPurity(tone, 1000.6, 48000) < 0.99);
        Assert.Equal(0, ToneAnalyzer.WorstPurity(new float[48000], 1000, 48000));
    }

    [Theory]
    [InlineData(48000), InlineData(44100), InlineData(16000)]
    public void Stream_that_starts_too_deep_stays_clean_and_settles(int rate)
    {
        var pipeline = new PlaybackPipeline();
        pipeline.SetOutputRate(48000);
        var buffer = new JitterBuffer(rate, JitterOptions.WiFi);
        pipeline.Attach(buffer);
        long sample = 0;
        void Send()
        {
            var pcm = new byte[rate / 100 * 2];
            for (int i = 0; i < pcm.Length; i += 2)
                System.Buffers.Binary.BinaryPrimitives.WriteInt16LittleEndian(
                    pcm.AsSpan(i), (short)Math.Round(3276.8 * Math.Sin(2 * Math.PI * 1000 * sample++ / rate)));
            buffer.Write(pcm);
        }
        for (int i = 0; i < 5; i++) Send();                // one frame (10 ms) more than wanted
        var second = new float[48000];
        for (int s = 0; s < 60; s++)
        {
            for (int i = 0; i < second.Length; i += 480) { pipeline.Read(second.AsSpan(i, 480)); Send(); }
            if (s == 0) continue;                          // fade-in
            double tone = 1000 * (1 + pipeline.CorrectionPpm / 1e6);
            Assert.True(ToneAnalyzer.WorstPurity(second, tone, 48000) > 0.99, $"second {s}");
        }
        Assert.Equal(0, buffer.Stats.Underflows);
        Assert.Equal(0, buffer.Stats.DroppedSamples);
        Assert.InRange(pipeline.CorrectionPpm, -50, 50);
    }

    [Fact]
    public void Gain_is_applied_and_loud_peaks_stay_below_full_scale()
    {
        var pipeline = new PlaybackPipeline { GainDb = 6.0206f };
        var output = new float[4800];
        var buffer = new JitterBuffer(48000, JitterOptions.WiFi);
        pipeline.Attach(buffer);
        for (int i = 0; i < 10; i++) buffer.Write(Constant(480, 8192));
        pipeline.Read(output.AsSpan(0, 2400));
        Assert.Equal(0.5f, output[2300], 2);
        Assert.False(pipeline.TakeLevel().Clipped);
        pipeline.GainDb = 30;
        pipeline.Read(output.AsSpan(0, 960));
        Assert.True(pipeline.TakeLevel() is { Clipped: true, Peak: <= 1f });
    }
}
