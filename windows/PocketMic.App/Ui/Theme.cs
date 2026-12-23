using System.Diagnostics;
using System.Drawing.Text;
using System.Runtime.InteropServices;
using Microsoft.Win32;

namespace PocketMic.App.Ui;

/// <summary>What the status band says at a glance.</summary>
internal enum Mood { Idle, Live, Muted, Attention }

/// <summary>A coloured area and what is written on it.</summary>
internal sealed record Field(Color Back, Color Text);

/// <summary>All colours of the design. The same names as in the phone app.</summary>
internal sealed record Palette
{
    public required bool IsDark { get; init; }
    public required Color Background { get; init; }
    public required Color Card { get; init; }
    public required Color Raised { get; init; }
    public required Color Outline { get; init; }
    /// <summary>A hairline between rows and around choices.</summary>
    public required Color Line { get; init; }
    public required Color Text { get; init; }
    public required Color Secondary { get; init; }
    public required Color Action { get; init; }
    public required Color OnAction { get; init; }

    /// <summary>Sound is flowing. Not used for anything else.</summary>
    public required Color Signal { get; init; }
    public required Color OnSignal { get; init; }
    public required Color Destructive { get; init; }
    public required Color Warning { get; init; }
    public required Field Idle { get; init; }
    public required Field Live { get; init; }
    public required Field Muted { get; init; }
    public required Field Attention { get; init; }
    public required Color Meter { get; init; }
    public required Color NearClipping { get; init; }

    public Field Of(Mood mood) => mood switch
    {
        Mood.Live => Live, Mood.Muted => Muted, Mood.Attention => Attention, _ => Idle,
    };

    // A meter on the yellow band. The light colours of the other meters would not be visible there.
    public static readonly Color WarningMeter = Hex(0x271A02), WarningClip = Hex(0x7D1800);

    public static readonly Palette Dark = new()
    {
        IsDark = true,
        Background = Hex(0x000000), Card = Hex(0x1D1D1F), Raised = Hex(0x2C2C2E), Outline = Hex(0x6E6E73), Line = Color.FromArgb(0x1F, Color.White),
        Text = Hex(0xF5F5F7), Secondary = Hex(0xA8A8AD), Action = Hex(0xF5F5F7), OnAction = Hex(0x1D1D1F),
        Signal = Hex(0x5CC4B3), OnSignal = Hex(0x04231F), Destructive = Hex(0xFF9D8F), Warning = Hex(0xF0A93B),
        Idle = new(Hex(0x1D1D1F), Hex(0xF5F5F7)), Live = new(Hex(0x087B6F), Color.White),
        Muted = new(Hex(0xF5F5F7), Hex(0x1D1D1F)), Attention = new(Hex(0xF0A93B), Hex(0x241700)),
        Meter = Hex(0xAEF7EA), NearClipping = Hex(0xFF8A70),
    };

    public static readonly Palette Light = new()
    {
        IsDark = false,
        Background = Hex(0xF5F5F7), Card = Hex(0xFFFFFF), Raised = Hex(0xE8E8ED), Outline = Hex(0x85858A), Line = Color.FromArgb(0x1A, Color.Black),
        Text = Hex(0x1D1D1F), Secondary = Hex(0x606065), Action = Hex(0x1D1D1F), OnAction = Color.White,
        Signal = Hex(0x0A7A6E), OnSignal = Color.White, Destructive = Hex(0xB02A1C), Warning = Hex(0x885300),
        Idle = new(Color.White, Hex(0x1D1D1F)), Live = new(Hex(0x087B6F), Color.White),
        Muted = new(Hex(0x1D1D1F), Hex(0xF5F5F7)), Attention = new(Hex(0xF5B754), Hex(0x241700)),
        Meter = Hex(0xAEF7EA), NearClipping = Hex(0xFF8A70),
    };

    /// <summary>In a Windows contrast theme only the colours of Windows count. Words and icons tell the state.</summary>
    private static Palette Contrast()
    {
        var plain = new Field(SystemColors.Window, SystemColors.WindowText);
        var strong = new Field(SystemColors.Highlight, SystemColors.HighlightText);
        return new()
        {
            IsDark = SystemColors.Window.GetBrightness() < 0.5,
            Background = SystemColors.Window, Card = SystemColors.Window, Raised = SystemColors.Control,
            Outline = SystemColors.WindowText, Line = SystemColors.WindowText, Text = SystemColors.WindowText, Secondary = SystemColors.WindowText,
            Action = SystemColors.Highlight, OnAction = SystemColors.HighlightText,
            Signal = SystemColors.Highlight, OnSignal = SystemColors.HighlightText,
            Destructive = SystemColors.WindowText, Warning = SystemColors.WindowText,
            Idle = plain, Live = strong, Muted = plain, Attention = plain,
            Meter = SystemColors.HighlightText, NearClipping = SystemColors.HighlightText,
        };
    }

    public static Palette Current => SystemInformation.HighContrast ? Contrast() : Application.IsDarkModeEnabled ? Dark : Light;

    private static Color Hex(int rgb) => Color.FromArgb(255, Color.FromArgb(rgb));

    /// <summary>For a button under the mouse.</summary>
    public static Color Brighter(Color c)
    {
        static int More(int part) => Math.Min(255, (int)Math.Round(part * 1.12));
        return Color.FromArgb(More(c.R), More(c.G), More(c.B));
    }

    /// <summary>A mix of two colours: 0 is only the first, 1 only the second.</summary>
    public static Color Mix(Color a, Color b, double share)
    {
        int Part(int from, int to) => (int)Math.Round(from + (to - from) * share);
        return Color.FromArgb(Part(a.R, b.R), Part(a.G, b.G), Part(a.B, b.B));
    }
}

/// <summary>Four sizes: the status word 36, titles 20, body 14, supporting 13. Two weights.</summary>
internal enum TextSize { Status = 36, Title = 20, Body = 14, Supporting = 13 }

internal static class Fonts
{
    private static readonly HashSet<string> Installed = [.. new InstalledFontCollection().Families.Select(f => f.Name)];
    private static readonly Dictionary<(TextSize, bool, int), Font> Made = [], MadeFixed = [];

    /// <param name="dpi">96 is a scale of 100 %.</param>
    public static Font Get(TextSize size, bool strong, int dpi)
    {
        if (Made.TryGetValue((size, strong, dpi), out var font)) return font;
        // Windows shortens the long names. Windows 10 does not have the Variable family.
        string variable = size >= TextSize.Title ? "Segoe UI Variable Display" : "Segoe UI Variable Text";
        string[] names = strong ? [variable + " Semibold", variable + " Semib", "Segoe UI Semibold"] : [variable, "Segoe UI"];
        string name = names.FirstOrDefault(Installed.Contains) ?? "Segoe UI";
        return Made[(size, strong, dpi)] = new Font(name, (float)((int)size * TextFactor * dpi / 96), GraphicsUnit.Pixel);
    }

    /// <summary>Letters of equal width, for addresses, codes and fingerprints.</summary>
    public static Font Fixed(TextSize size, bool strong, int dpi)
    {
        if (MadeFixed.TryGetValue((size, strong, dpi), out var font)) return font;
        return MadeFixed[(size, strong, dpi)] = new Font("Consolas", (float)((int)size * TextFactor * dpi / 96),
            strong ? FontStyle.Bold : FontStyle.Regular, GraphicsUnit.Pixel);
    }

    /// <summary>The user's choice under Settings, Accessibility, Text size: from 1 to 2.25.</summary>
    public static double TextFactor { get; } =
        Registry.GetValue(@"HKEY_CURRENT_USER\Software\Microsoft\Accessibility", "TextScaleFactor", 100) is int percent
            ? Math.Clamp(percent, 100, 225) / 100.0 : 1;
}

/// <summary>Everything moves on one curve. Without animations in Windows nothing moves at all.</summary>
internal static partial class Motion
{
    public const int StatusMs = 400, PressMs = 180, ProgressMs = 1100;

    /// <summary>Time in milliseconds. The preview program replaces it, so that it can save every single step.</summary>
    public static Func<double> Now { get; set; } = () => Stopwatch.GetTimestamp() * 1000.0 / Stopwatch.Frequency;

    /// <summary>True if the user has turned animations off in Windows, under Accessibility, Visual effects.</summary>
    public static bool Reduced => Forced is { } forced ? !forced : !SystemParametersInfo(0x1042, 0, out int on, 0) || on == 0;   // SPI_GETCLIENTAREAANIMATION

    /// <summary>Only for the preview program: draws with or without animations, whatever the setting of the computer is.</summary>
    public static bool? Forced { get; set; }

    /// <summary>The curve 0.32, 0.72, 0, 1 from the design. Both values go from 0 to 1.</summary>
    public static double Ease(double time)
    {
        static double Bezier(double a, double b, double t) => 3 * a * t * (1 - t) * (1 - t) + 3 * b * t * t * (1 - t) + t * t * t;
        double low = 0, high = 1;
        for (int i = 0; i < 20; i++)
        {
            double middle = (low + high) / 2;
            if (Bezier(0.32, 0, middle) < time) low = middle; else high = middle;
        }
        return Bezier(0.72, 1, low);
    }

    [LibraryImport("user32.dll", EntryPoint = "SystemParametersInfoW")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static partial bool SystemParametersInfo(uint action, uint parameter, out int value, uint flags);
}

/// <summary>
/// One value that glides to its target and repaints its control on the way. A new target may
/// come at any time. Then the value turns around where it is, and a shorter way takes less time.
/// </summary>
internal sealed class Transition : IDisposable
{
    private readonly System.Windows.Forms.Timer _timer = new() { Interval = 10 };
    private readonly double _msPerUnit;
    private double _from, _to, _start, _duration;

    /// <param name="ms">The time for the whole way from <paramref name="start"/> to <paramref name="end"/>.</param>
    public Transition(Control owner, double start, double end, int ms)
    {
        (_from, _to, _msPerUnit) = (start, start, ms / Math.Abs(end - start));
        _timer.Tick += (_, _) =>
        {
            if (!Running) _timer.Stop();
            owner.Invalidate();
        };
    }

    public bool Running => Motion.Now() - _start < _duration;

    public double Value => Running ? _from + (_to - _from) * Motion.Ease((Motion.Now() - _start) / _duration) : _to;

    public void GoTo(double target) => Run(Value, target);

    public void Run(double from, double target)
    {
        if (from == target && _to == target) return;
        (_from, _to, _start) = (from, target, Motion.Now());
        _duration = Motion.Reduced ? 0 : Math.Abs(target - from) * _msPerUnit;
        _timer.Start();
    }

    public void Dispose() => _timer.Dispose();
}

/// <summary>The supplied logo files.</summary>
internal static class Icons
{
    public static Icon App { get; } = Load("PocketMic", SystemInformation.IconSize);

    /// <param name="state">waiting, live, muted or problem.</param>
    public static Icon Small(string state, bool onDark) => Load($"{state}-{(onDark ? "dark" : "light")}", SystemInformation.SmallIconSize);

    /// <summary>The taskbar has its own setting for dark and light.</summary>
    public static bool TaskbarIsDark =>
        Registry.GetValue(@"HKEY_CURRENT_USER\Software\Microsoft\Windows\CurrentVersion\Themes\Personalize", "SystemUsesLightTheme", 0) is not 1;

    private static Icon Load(string name, Size size)
    {
        using var file = typeof(Icons).Assembly.GetManifestResourceStream(name + ".ico")!;
        return new Icon(file, size);
    }
}
