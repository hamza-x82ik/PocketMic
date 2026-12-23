using System.Drawing.Drawing2D;

namespace PocketMic.App.Ui;

internal enum Glyph { Phone, Wifi, Bluetooth, Cable, CallApp }

internal static class Shapes
{
    /// <summary>Round shapes get smooth edges, and straight edges stay sharp because they end between two pixels.</summary>
    public static void Smooth(Graphics g)
    {
        g.SmoothingMode = SmoothingMode.AntiAlias;
        g.PixelOffsetMode = PixelOffsetMode.Half;
    }

    public static GraphicsPath Rounded(RectangleF area, float radius)
    {
        var path = new GraphicsPath();
        float d = Math.Min(2 * radius, Math.Min(area.Width, area.Height));
        path.AddArc(area.X, area.Y, d, d, 180, 90);
        path.AddArc(area.Right - d, area.Y, d, d, 270, 90);
        path.AddArc(area.Right - d, area.Bottom - d, d, d, 0, 90);
        path.AddArc(area.X, area.Bottom - d, d, d, 90, 90);
        path.CloseFigure();
        return path;
    }

    /// <summary>
    /// The icons of the design: a grid of 24 px, lines with round ends. The lines are 2 px in
    /// the design. GDI+ draws thin lines paler than a browser, so they are a little wider here.
    /// </summary>
    public static void Draw(Graphics g, Glyph glyph, RectangleF area, Color color)
    {
        var before = g.Save();
        g.TranslateTransform(area.X, area.Y);
        g.ScaleTransform(area.Width / 24, area.Height / 24);
        using var pen = new Pen(color, 2.5f) { StartCap = LineCap.Round, EndCap = LineCap.Round, LineJoin = LineJoin.Round };
        switch (glyph)
        {
            case Glyph.Phone:
                using (var body = Rounded(new RectangleF(7, 2.5f, 10, 19), 2.5f)) g.DrawPath(pen, body);
                g.DrawLine(pen, 11, 18.5f, 13, 18.5f);
                break;
            case Glyph.Wifi:
                // Three waves around the same middle line, and a dot.
                g.DrawArc(pen, -1, 5.88f, 26, 26, 226.2f, 87.6f);
                g.DrawArc(pen, 4, 10.6f, 16, 16, 224.6f, 90.8f);
                g.DrawArc(pen, 8.4f, 15.3f, 7.2f, 7.2f, 226, 88);
                using (var dot = new SolidBrush(color)) g.FillEllipse(dot, 10.4f, 17.9f, 3.2f, 3.2f);
                break;
            case Glyph.Bluetooth:
                g.DrawLines(pen, [new PointF(6.5f, 7.5f), new(17.5f, 16.5f), new(12, 21), new(12, 3), new(17.5f, 7.5f), new(6.5f, 16.5f)]);
                break;
            case Glyph.Cable:
                g.DrawLine(pen, 8, 3, 8, 8);
                g.DrawLine(pen, 16, 3, 16, 8);
                g.DrawLine(pen, 12, 17.5f, 12, 21);
                using (var plug = new GraphicsPath())
                {
                    plug.AddLine(5.5f, 8, 18.5f, 8);
                    plug.AddArc(5.5f, 4.5f, 13, 13, 0, 180);
                    plug.CloseFigure();
                    g.DrawPath(pen, plug);
                }
                break;
            case Glyph.CallApp:
                g.DrawPolygon(pen, [new PointF(4, 5), new(20, 5), new(20, 16), new(11, 16), new(7, 20), new(7, 16), new(4, 16)]);
                break;
        }
        g.Restore(before);
    }
}
