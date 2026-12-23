using System.Diagnostics;
using System.Drawing.Imaging;
using System.Runtime.InteropServices;
using PocketMic.App.Ui;
using PocketMic.Core.Audio;
using PocketMic.Core.Server;

namespace PocketMic.Preview;

/// <summary>
/// Saves a picture of the main window in every state, with made-up sample values.
/// Usage: PocketMic.Preview (folder) (dark or light)
/// It opens no sound device, no network connection and no settings.
/// </summary>
internal static partial class Program
{
    [STAThread]
    private static void Main(string[] args)
    {
        string folder = Directory.CreateDirectory(args[0]).FullName;
        bool dark = args[1] == "dark";
        ApplicationConfiguration.Initialize();
        Application.SetColorMode(dark ? SystemColorMode.Dark : SystemColorMode.Classic);

        foreach (var state in Enum.GetValues<ReceiverState>())
        {
            using var window = new MicWindow();
            window.View.Show(new MainFacts(state, "Galaxy A32", false, "CABLE Input", 0));
            window.FitHeight();
            window.Show();
            window.ShowState(state.ToString().ToLowerInvariant());

            // One simulated second: a louder sound first, then a steady one.
            var clock = Stopwatch.StartNew();
            while (clock.ElapsedMilliseconds < 1000)
            {
                double db = state != ReceiverState.Live ? -100 : clock.ElapsedMilliseconds < 500 ? -23 : -25;
                float peak = db <= -100 ? 0 : (float)Math.Pow(10, db / 20);
                window.View.ShowLevel(new AudioLevel(peak, peak, false), 0, 0.03);
                Application.DoEvents();
                Thread.Sleep(30);
            }
            Save(window, Path.Combine(folder, $"{state} {args[1]}.png"));
            Console.WriteLine($"{state} {args[1]}: {window.ClientSize.Width} x {window.ClientSize.Height} at {window.DeviceDpi} dpi, {Fonts.Get(TextSize.Status, true, 96).Name}");
        }
    }

    /// <summary>The window draws itself into the picture, with its title bar and without anything behind it.</summary>
    private static void Save(Form window, string path)
    {
        using var image = new Bitmap(window.Width, window.Height);
        using (var g = Graphics.FromImage(image))
        {
            nint target = g.GetHdc();
            bool drawn = PrintWindow(window.Handle, target, 2);          // 2 = fully drawn
            g.ReleaseHdc(target);
            if (!drawn) throw new InvalidOperationException("The window did not draw itself.");
        }
        // Windows adds an invisible border for resizing. Only the visible part belongs in the picture.
        Marshal.ThrowExceptionForHR(DwmGetWindowAttribute(window.Handle, 9, out var seen, Marshal.SizeOf<Edges>()));
        var visible = Rectangle.FromLTRB(seen.Left - window.Left, seen.Top - window.Top, seen.Right - window.Left, seen.Bottom - window.Top);
        visible.Intersect(new Rectangle(Point.Empty, image.Size));
        using var cut = image.Clone(visible, image.PixelFormat);
        cut.Save(path, ImageFormat.Png);
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct Edges { public int Left, Top, Right, Bottom; }

    [LibraryImport("dwmapi.dll")]
    private static partial int DwmGetWindowAttribute(nint window, int attribute, out Edges value, int size);

    [LibraryImport("user32.dll")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static partial bool PrintWindow(nint window, nint target, uint flags);
}
