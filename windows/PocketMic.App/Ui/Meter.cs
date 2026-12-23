using System.Drawing.Drawing2D;
using PocketMic.Core.Audio;

namespace PocketMic.App.Ui;

/// <summary>
/// How a level meter moves: up at once, down with 24 dB per second. The peak line waits one
/// second and then falls with 40 dB per second. The same rules as in the phone app.
/// </summary>
internal sealed class MeterBallistics
{
    public const double Floor = -60, NearClippingDb = -3, Nothing = -90;
    private double _hold, _loud;

    public double Level { get; private set; } = Floor;
    public double Peak { get; private set; } = Floor;
    public bool NearClipping => Level > NearClippingDb;

    /// <summary>Stays true for 1.5 seconds, so the words "Too loud" do not flicker.</summary>
    public bool TooLoud => _loud > 0;

    public void Step(double db, double seconds)
    {
        if (db <= Nothing)
        {
            // Nothing arrives. Old speech must not stay on the screen.
            Reset();
            return;
        }
        double target = Math.Clamp(db, Floor, 0);
        Level = target > Level ? target : Math.Max(target, Level - 24 * seconds);
        if (Level >= Peak) (Peak, _hold) = (Level, 1);
        else if ((_hold -= seconds) < 0) Peak = Math.Max(Floor, Peak - 40 * seconds);
        _loud = target > NearClippingDb ? 1.5 : _loud - seconds;
    }

    public void Reset() => (Level, Peak, _hold, _loud) = (Floor, Floor, 0, 0);

    /// <summary>-60 dB is an empty meter and 0 dB a full one.</summary>
    public static double Fraction(double db) => Math.Clamp((db - Floor) / -Floor, 0, 1);

    /// <summary>
    /// The pipeline measures what goes to the sound device, after the volume boost and the
    /// limiter. Both are known, so this calculates back to what came from the phone.
    /// </summary>
    public static double BeforeBoostDb(float sentPeak, double boostDb)
    {
        const double knee = 0.8;                             // from PlaybackPipeline.SoftLimit
        double peak = sentPeak <= knee ? sentPeak : knee + (1 - knee) * Math.Atanh(Math.Min((sentPeak - knee) / (1 - knee), 0.9999));
        double db = AudioLevel.ToDb((float)peak);
        return db <= Nothing ? db : db - boostDb;
    }
}

internal static class MeterDrawing
{
    /// <summary>A long bar of slats, 7 px wide with gaps of 3 px. The empty slats stay visible in silence.</summary>
    public static void Bar(Graphics g, Rectangle area, MeterBallistics meter, Color empty, Color lit, Color peak, double scale)
    {
        using var shape = Shapes.Rounded(area, area.Height / 2f);
        using (var brush = Slats(area, empty, scale)) g.FillPath(brush, shape);

        int filled = (int)Math.Round(area.Width * MeterBallistics.Fraction(meter.Level));
        if (filled > 0)
        {
            var before = g.Save();
            g.SetClip(new Rectangle(area.X, area.Y, filled, area.Height));
            using (var brush = Slats(area, lit, scale)) g.FillPath(brush, shape);
            g.Restore(before);
        }
        double top = MeterBallistics.Fraction(meter.Peak);
        if (top <= 0.02) return;
        float line = (float)(3 * scale);
        using var mark = new SolidBrush(peak);
        g.FillRectangle(mark, area.X + (float)(area.Width * top) - line, area.Y, line, area.Height);
    }

    /// <summary>A brush that repeats one slat and one gap, so the round ends of the bar stay smooth.</summary>
    private static TextureBrush Slats(Rectangle area, Color color, double scale)
    {
        int step = Math.Max(2, (int)Math.Round(10 * scale));
        using var tile = new Bitmap(step, 1);
        for (int x = 0; x < step; x++) tile.SetPixel(x, 0, x < (int)Math.Round(7 * scale) ? color : Color.Transparent);
        var brush = new TextureBrush(tile, WrapMode.Tile);
        brush.TranslateTransform(area.X, area.Y);
        return brush;
    }
}
