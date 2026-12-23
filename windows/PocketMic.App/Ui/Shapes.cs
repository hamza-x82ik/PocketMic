using System.Drawing.Drawing2D;
using System.Drawing.Imaging;
using System.Drawing.Text;

namespace PocketMic.App.Ui;

internal enum Glyph { Phone, Wifi, Bluetooth, Cable, CallApp, Check, Warning }

internal static class Shapes
{
    /// <summary>Round shapes get smooth edges, and straight edges stay sharp because they end between two pixels.</summary>
    public static void Smooth(Graphics g)
    {
        g.SmoothingMode = SmoothingMode.AntiAlias;
        g.PixelOffsetMode = PixelOffsetMode.Half;
    }

    /// <summary>
    /// Text that can change its size: the status word and the labels of buttons. Windows gives
    /// letters coloured edges, and those would become visible while the text grows. So these
    /// letters get grey edges, also when nothing moves. All other text is normal Windows text.
    /// </summary>
    public static void Text(Graphics g, string text, Font font, Color color, RectangleF area, bool middle = false,
        HotkeyPrefix keys = HotkeyPrefix.None)
    {
        using var format = Format(middle, keys);
        using var ink = new SolidBrush(color);
        g.TextRenderingHint = TextRenderingHint.AntiAliasGridFit;
        g.TextContrast = 0;                                  // otherwise dark letters look thin
        g.DrawString(text, font, ink, area, format);
        g.TextRenderingHint = TextRenderingHint.SystemDefault;
    }

    /// <summary>How many lines <see cref="Text"/> needs.</summary>
    public static int Lines(string text, Font font, int width)
    {
        using var paper = new Bitmap(1, 1);
        using var g = Graphics.FromImage(paper);
        g.TextRenderingHint = TextRenderingHint.AntiAliasGridFit;
        using var format = Format(false, HotkeyPrefix.None);
        g.MeasureString(text, font, new SizeF(width, 10_000), format, out _, out int lines);
        return Math.Max(1, lines);
    }

    private static StringFormat Format(bool middle, HotkeyPrefix keys)
    {
        var format = new StringFormat(StringFormat.GenericTypographic) { HotkeyPrefix = keys };
        format.FormatFlags &= ~StringFormatFlags.LineLimit;
        if (!middle) return format;
        format.FormatFlags |= StringFormatFlags.NoWrap;
        (format.Alignment, format.LineAlignment) = (StringAlignment.Center, StringAlignment.Center);
        return format;
    }

    /// <summary>
    /// Draws something smaller, around its middle. Windows cannot draw text in sizes between two
    /// pixels, so it goes into a picture first and the picture is scaled. A browser does the same.
    /// </summary>
    /// <param name="draw">Draws at 0, 0 on the background colour.</param>
    public static void Scaled(Graphics g, Rectangle area, double scale, double opacity, Color background, Action<Graphics> draw)
    {
        if (area.Width <= 0 || area.Height <= 0) return;
        using var picture = new Bitmap(area.Width, area.Height, PixelFormat.Format32bppPArgb);
        using (var inside = Graphics.FromImage(picture))
        {
            inside.Clear(background);
            Smooth(inside);
            draw(inside);
        }
        float width = (float)(area.Width * scale), height = (float)(area.Height * scale);
        float x = area.X + (area.Width - width) / 2, y = area.Y + (area.Height - height) / 2;
        using var look = new ImageAttributes();
        look.SetColorMatrix(new ColorMatrix { Matrix33 = (float)opacity });
        look.SetWrapMode(WrapMode.TileFlipXY);               // no pale edge around the picture
        var before = g.Save();
        g.InterpolationMode = InterpolationMode.HighQualityBicubic;
        g.PixelOffsetMode = PixelOffsetMode.Half;
        g.DrawImage(picture, [new PointF(x, y), new(x + width, y), new(x, y + height)],
            new RectangleF(0, 0, area.Width, area.Height), GraphicsUnit.Pixel, look);
        g.Restore(before);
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
            case Glyph.Check:
                g.DrawLines(pen, [new PointF(5, 12.5f), new(9.5f, 17), new(19, 7)]);
                break;
            case Glyph.Warning:
                g.DrawPolygon(pen, [new PointF(12, 4), new(21.2f, 20), new(2.8f, 20)]);
                g.DrawLine(pen, 12, 10, 12, 14.5f);
                using (var dot = new SolidBrush(color)) g.FillEllipse(dot, 10.75f, 16.3f, 2.5f, 2.5f);
                break;
        }
        g.Restore(before);
    }
}
