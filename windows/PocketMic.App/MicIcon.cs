using System.Drawing.Drawing2D;
using System.Runtime.InteropServices;

namespace PocketMic.App;

/// <summary>Draws the microphone icon in the colour of the current state.</summary>
internal static partial class MicIcon
{
    public static Icon Create(Color background, bool crossedOut)
    {
        using var bitmap = new Bitmap(32, 32);
        using (var g = Graphics.FromImage(bitmap))
        {
            g.SmoothingMode = SmoothingMode.AntiAlias;
            using var fill = new SolidBrush(background);
            g.FillEllipse(fill, 0, 0, 31, 31);
            using var body = new GraphicsPath();
            body.AddArc(12, 5, 8, 8, 180, 180);
            body.AddArc(12, 12, 8, 8, 0, 180);
            body.CloseFigure();
            g.FillPath(Brushes.White, body);
            using var pen = new Pen(Color.White, 2.2f) { StartCap = LineCap.Round, EndCap = LineCap.Round };
            g.DrawArc(pen, 9, 9, 14, 14, 10, 160);
            g.DrawLine(pen, 16, 23, 16, 26);
            if (crossedOut) g.DrawLine(pen, 7, 7, 25, 25);
        }
        // Icon.FromHandle does not own the handle, so copy the icon and free the handle.
        nint handle = bitmap.GetHicon();
        try
        {
            using var temporary = Icon.FromHandle(handle);
            return (Icon)temporary.Clone();
        }
        finally
        {
            DestroyIcon(handle);
        }
    }

    [LibraryImport("user32.dll")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static partial bool DestroyIcon(nint handle);
}
