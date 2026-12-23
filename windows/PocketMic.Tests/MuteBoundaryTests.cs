using PocketMic.Core.Audio;
using Xunit;

namespace PocketMic.Tests;

/// <summary>
/// After the laptop has handled a mute, the very next block for the sound device must
/// be completely silent, and nothing from before may come back later. Sound that Windows
/// or the sound card already took over is not covered. That needs a test with real devices.
/// </summary>
public class MuteBoundaryTests
{
    private const int Callback = 480;
    private const short Before = 16000, During = 26000, After = 4000;

    private static (PlaybackPipeline Pipeline, JitterBuffer Buffer, Action<short> Send, Func<float[]> Play) Create(int rate)
    {
        var pipeline = new PlaybackPipeline();
        var buffer = new JitterBuffer(rate, JitterOptions.WiFi);
        pipeline.Attach(buffer);
        return (pipeline, buffer, value => buffer.Write(AudioTests.Constant(rate / 100, value)), () =>
        {
            var output = new float[Callback];
            pipeline.Read(output);
            return output;
        });
    }

    private static float Peak(float[] samples) => samples.Max(Math.Abs);

    [Theory]
    [InlineData(48000), InlineData(44100), InlineData(16000)]
    public void First_block_after_the_mute_is_silent_and_nothing_old_returns(int rate)
    {
        var (_, buffer, send, play) = Create(rate);
        for (int i = 0; i < 6; i++) send(Before);
        Assert.Equal(Before / 32768f, play()[^1], 2);
        Assert.Equal(Before / 32768f, play()[^1], 2);

        buffer.SetMuted(true);
        Assert.Equal(0, Peak(play()));
        for (int i = 0; i < 10; i++) { send(During); Assert.Equal(0, Peak(play())); }

        buffer.SetMuted(false);
        Assert.Equal(0, Peak(play()));                     // the queue fills again
        float loudest = 0, last = 0;
        for (int i = 0; i < 20; i++)
        {
            send(After);
            var block = play();
            loudest = Math.Max(loudest, Peak(block));
            last = block[^1];
        }
        Assert.Equal(After / 32768f, last, 3);
        // The filter may overshoot a little. Anything larger would be the louder sound from before.
        Assert.InRange(loudest, After / 32768f, After / 32768f * 1.2f);
    }

    [Theory]
    [InlineData(48000), InlineData(44100), InlineData(16000)]
    public void Mute_and_unmute_between_two_blocks_leaves_nothing_old(int rate)
    {
        var (_, buffer, send, play) = Create(rate);
        for (int i = 0; i < 6; i++) send(Before);
        play();
        for (int i = 0; i < 5; i++) { buffer.SetMuted(true); buffer.SetMuted(false); }
        Assert.Equal(0, Peak(play()));
        for (int i = 0; i < 12; i++) { send(After); Assert.InRange(Peak(play()), 0, After / 32768f * 1.2f); }
    }
}
