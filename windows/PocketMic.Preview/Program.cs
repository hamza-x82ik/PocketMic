using System.Drawing.Imaging;
using System.Runtime.InteropServices;
using PocketMic.App.Ui;
using PocketMic.Core.Audio;
using PocketMic.Core.Server;

namespace PocketMic.Preview;

/// <summary>
/// Saves pictures of the main window with made-up sample values: every state, and every step
/// of the animations. Usage: PocketMic.Preview (folder) (dark or light) [still]
/// It opens no sound device, no network connection and no settings.
/// </summary>
internal static partial class Program
{
    private const int StepMs = 20;

    [STAThread]
    private static void Main(string[] args)
    {
        string folder = Directory.CreateDirectory(args[0]).FullName, theme = args[1];
        string motion = Directory.CreateDirectory(Path.Combine(folder, "motion")).FullName;
        ApplicationConfiguration.Initialize();
        Application.SetColorMode(theme.StartsWith("dark") ? SystemColorMode.Dark : SystemColorMode.Classic);

        // This program moves the clock itself, so the pictures do not depend on the speed of the computer.
        double now = 0;
        var realClock = Motion.Now;
        Motion.Now = () => now;

        using var window = new MicWindow();
        Change(window, ReceiverState.Waiting);
        window.Show();
        Cursor.Position = new Point(5000, 5000);             // the pointer would light up what is under it
        Note($"{theme}: {window.DeviceDpi} dpi, text size {Fonts.TextFactor:P0}, {Fonts.Get(TextSize.Status, true, 96).Name}, animations in Windows are {(Motion.Reduced ? "off" : "on")}, contrast theme {SystemInformation.HighContrast}");
        Motion.Forced = true;
        Samples.SaveAll(window, name => Save(window, Path.Combine(folder, $"{name} {theme}.png")), seconds => { now += seconds * 1000; });
        SaveMenu(Path.Combine(folder, $"Tray menu {theme}.png"));
        if (args.Length > 2)
        {
            File.WriteAllLines(Path.Combine(folder, $"facts {theme}.txt"), Notes);
            return;                                          // only the still pictures
        }
        window.View.Show(Sample(ReceiverState.Waiting));
        window.FitHeight();
        now += 10_000;

        void Steps(string name, int ms)
        {
            for (int at = 0; at <= ms; at += StepMs, now += StepMs)
            {
                Sound(window, StepMs / 1000.0);
                Save(window, Path.Combine(motion, $"{name} {theme} {at:000}.png"));
            }
            now += 10_000;
        }

        Save(window, Path.Combine(folder, $"Waiting {theme}.png"));
        foreach (var (state, name) in new[] {
            (ReceiverState.Live, "waiting-live"), (ReceiverState.Muted, "live-muted"), (ReceiverState.Live, "muted-live"), (ReceiverState.Waiting, "live-waiting") })
        {
            Change(window, state);
            Steps(name, Motion.StatusMs);
            for (int i = 0; i < 50; i++) Sound(window, 0.02);
            Save(window, Path.Combine(folder, $"{state} {theme}.png"));
        }

        // A real mouse message for the real button: hold it, then let it go.
        nint button = window.View.Diagnostics.Handle, middle = (15 << 16) | 40;
        SendMessage(button, 0x0201, 1, middle);              // WM_LBUTTONDOWN
        Steps("press", Motion.PressMs);
        SendMessage(button, 0x0202, 0, middle);              // WM_LBUTTONUP
        Steps("release", Motion.PressMs);

        Motion.Now = realClock;
        MeasureFrames(window);

        // With animations off in Windows, the new status must be there at once.
        Motion.Forced = false;
        now = 0;
        Motion.Now = () => now;
        Change(window, ReceiverState.Muted);
        Save(window, Path.Combine(motion, $"no-animations {theme} 000.png"));
        File.WriteAllLines(Path.Combine(folder, $"facts {theme}.txt"), Notes);
    }

    private static MainFacts Sample(ReceiverState state) => Samples.Paired with { State = state };

    private static void SaveMenu(string path)
    {
        using var menu = new TrayMenu(() => { }, () => { }, () => { });
        menu.Show(Sample(ReceiverState.Live));
        menu.Show(20, 20);
        Application.DoEvents();
        using var image = new Bitmap(menu.Width, menu.Height);
        menu.DrawToBitmap(image, menu.ClientRectangle);
        image.Save(path, ImageFormat.Png);
        menu.Close();
    }

    private static readonly List<string> Notes = [];

    private static void Note(string text)
    {
        Notes.Add(text);
        Console.WriteLine(text);
    }

    private static ReceiverState _state;

    private static void Change(MicWindow window, ReceiverState state)
    {
        _state = state;
        window.View.Show(Sample(state));
        window.FitHeight();
        window.ShowState(Sample(state).IconName);
    }

    /// <summary>A sample level: steady while live, nothing otherwise.</summary>
    private static void Sound(MicWindow window, double seconds)
    {
        float peak = _state == ReceiverState.Live ? (float)Math.Pow(10, -24 / 20.0) : 0;
        window.View.ShowLevel(new AudioLevel(peak, peak, false), 0, seconds);
    }

    /// <summary>Plays one status change in real time and counts how often the window really draws it.</summary>
    private static void MeasureFrames(MicWindow window)
    {
        var painted = new List<double>();
        var band = window.View.Controls[0];
        band.Paint += (_, _) => painted.Add(Motion.Now());
        Change(window, ReceiverState.Live);
        double start = Motion.Now();
        while (Motion.Now() - start < Motion.StatusMs)
        {
            Application.DoEvents();
            Thread.Sleep(1);
        }
        double longest = painted.Zip(painted.Skip(1), (a, b) => b - a).DefaultIfEmpty(0).Max();
        Note($"Real time: {painted.Count} frames in {Motion.StatusMs} ms, longest gap {longest:F0} ms");
    }

    /// <summary>The window draws itself into the picture, with its title bar and without anything behind it.</summary>
    private static void Save(Form window, string path)
    {
        window.Refresh();
        Application.DoEvents();
        _ = DwmFlush();                                      // wait until Windows has the new picture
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
    private static partial int DwmFlush();

    [LibraryImport("dwmapi.dll")]
    private static partial int DwmGetWindowAttribute(nint window, int attribute, out Edges value, int size);

    [LibraryImport("user32.dll", EntryPoint = "SendMessageW")]
    private static partial nint SendMessage(nint window, int message, nint first, nint second);

    [LibraryImport("user32.dll")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static partial bool PrintWindow(nint window, nint target, uint flags);
}
