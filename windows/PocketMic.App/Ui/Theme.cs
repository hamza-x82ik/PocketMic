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

    public static readonly Palette Dark = new()
    {
        IsDark = true,
        Background = Hex(0x000000), Card = Hex(0x1D1D1F), Raised = Hex(0x2C2C2E), Outline = Hex(0x6E6E73),
        Text = Hex(0xF5F5F7), Secondary = Hex(0xA8A8AD), Action = Hex(0xF5F5F7), OnAction = Hex(0x1D1D1F),
        Signal = Hex(0x5CC4B3), OnSignal = Hex(0x04231F), Destructive = Hex(0xFF9D8F), Warning = Hex(0xF0A93B),
        Idle = new(Hex(0x1D1D1F), Hex(0xF5F5F7)), Live = new(Hex(0x087B6F), Color.White),
        Muted = new(Hex(0xF5F5F7), Hex(0x1D1D1F)), Attention = new(Hex(0xF0A93B), Hex(0x241700)),
        Meter = Hex(0xAEF7EA), NearClipping = Hex(0xFF8A70),
    };

    public static readonly Palette Light = new()
    {
        IsDark = false,
        Background = Hex(0xF5F5F7), Card = Hex(0xFFFFFF), Raised = Hex(0xE8E8ED), Outline = Hex(0x85858A),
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
            Outline = SystemColors.WindowText, Text = SystemColors.WindowText, Secondary = SystemColors.WindowText,
            Action = SystemColors.Highlight, OnAction = SystemColors.HighlightText,
            Signal = SystemColors.Highlight, OnSignal = SystemColors.HighlightText,
            Destructive = SystemColors.WindowText, Warning = SystemColors.WindowText,
            Idle = plain, Live = strong, Muted = plain, Attention = plain,
            Meter = SystemColors.HighlightText, NearClipping = SystemColors.HighlightText,
        };
    }

    public static Palette Current => SystemInformation.HighContrast ? Contrast() : Application.IsDarkModeEnabled ? Dark : Light;

    private static Color Hex(int rgb) => Color.FromArgb(255, Color.FromArgb(rgb));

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
    private static readonly Dictionary<(TextSize, bool, int), Font> Made = [];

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

    /// <summary>The user's choice under Settings, Accessibility, Text size: from 1 to 2.25.</summary>
    public static double TextFactor { get; } =
        Registry.GetValue(@"HKEY_CURRENT_USER\Software\Microsoft\Accessibility", "TextScaleFactor", 100) is int percent
            ? Math.Clamp(percent, 100, 225) / 100.0 : 1;
}

/// <summary>Everything moves on one curve. Without animations in Windows nothing moves at all.</summary>
internal static partial class Motion
{
    public const int StatusMs = 400;

    public static bool Reduced => !SystemParametersInfo(0x1042, 0, out int on, 0) || on == 0;     // SPI_GETCLIENTAREAANIMATION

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

/// <summary>The supplied logo files.</summary>
internal static class Icons
{
    public static Icon App { get; } = Load("PocketMic", SystemInformation.IconSize);

    /// <param name="state">waiting, live, muted or problem.</param>
    public static Icon Small(string state, bool onDark) => Load($"{state}-{(onDark ? "dark" : "light")}", SystemInformation.SmallIconSize);

    private static Icon Load(string name, Size size)
    {
        using var file = typeof(Icons).Assembly.GetManifestResourceStream(name + ".ico")!;
        return new Icon(file, size);
    }
}
