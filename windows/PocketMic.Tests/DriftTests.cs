using PocketMic.Core.Audio;
using Xunit;

namespace PocketMic.Tests;

/// <summary>Long simulations, in their own class so they run next to the short tests.</summary>
public class DriftTests
{
    [Theory]
    [InlineData(300), InlineData(-300)]
    public void Clock_drift_is_corrected_over_an_hour(int ppm)
    {
        // Simulated: the phone clock runs 300 ppm fast or slow, far more than real hardware.
        var pipeline = new PlaybackPipeline();
        pipeline.SetOutputRate(48000);
        var buffer = new JitterBuffer(48000, JitterOptions.WiFi);
        pipeline.Attach(buffer);
        var frame = AudioTests.Constant(480, 1000);
        var output = new float[480];
        double owed = 0, correctionSum = 0;
        const int Blocks = 360_000;                        // one hour of 10 ms blocks
        for (int i = 0; i < 4; i++) buffer.Write(frame);
        for (int block = 0; block < Blocks; block++)
        {
            owed += 1 + ppm / 1e6;
            while (owed >= 1) { buffer.Write(frame); owed--; }
            pipeline.Read(output);
            if (block >= Blocks / 2) correctionSum += pipeline.CorrectionPpm;
        }
        Assert.Equal(0, buffer.Stats.Underflows);
        Assert.Equal(0, buffer.Stats.DroppedSamples);
        Assert.InRange(buffer.Stats.DepthMs, 20, 60);
        // The momentary value swings as frames and reads drift past each other, so check the average.
        Assert.InRange(correctionSum / (Blocks / 2), ppm - 20, ppm + 20);
    }
}
