using System.Runtime.InteropServices;

namespace PocketMic.App.Ui;

/// <summary>
/// A normal Windows window with the colours of the design. The title bar is the real one, so
/// moving, minimising, closing and all system shortcuts work as in every other program.
/// </summary>
internal partial class MicWindow : Form
{
    private Icon? _small;

    public MicWindow()
    {
        Text = "PocketMic";
        AutoScaleMode = AutoScaleMode.None;                  // every part calculates its own size
        FormBorderStyle = FormBorderStyle.Sizable;
        MaximizeBox = false;
        StartPosition = FormStartPosition.CenterScreen;
        Icon = Icons.App;
        View.Dock = DockStyle.Fill;
        Controls.Add(View);
    }

    public MainView View { get; } = new();

    /// <summary>540 wide. As high as the contents, but never higher than the screen allows. Then the contents scroll.</summary>
    public void FitHeight()
    {
        int width = this.Px(540);
        var frame = Size - ClientSize;
        int limit = Screen.FromControl(this).WorkingArea.Height;
        int height = Math.Min(View.HeightFor(width) + frame.Height, limit);
        MinimumSize = MaximumSize = Size.Empty;
        ClientSize = new Size(width, height - frame.Height);
        MinimumSize = new Size(Width, Math.Min(this.Px(320), height));
        MaximumSize = new Size(Width, limit);
    }

    /// <param name="state">waiting, live, muted or problem.</param>
    public void ShowState(string state)
    {
        // The taskbar keeps the app icon. Only the small one in the title bar shows the state.
        var before = _small;
        _small = Icons.Small(state, Palette.Current.IsDark);
        SendMessage(Handle, 0x0080, 0, _small.Handle);       // WM_SETICON, the small icon
        before?.Dispose();
    }

    protected override void OnHandleCreated(EventArgs e)
    {
        base.OnHandleCreated(e);
        ColorTitleBar();
    }

    protected override void OnDpiChanged(DpiChangedEventArgs e)
    {
        base.OnDpiChanged(e);
        FitHeight();
    }

    /// <summary>Windows 10 ignores the exact colours and only makes the title bar dark or light.</summary>
    private void ColorTitleBar()
    {
        if (SystemInformation.HighContrast) return;
        var colors = Palette.Current;
        int dark = colors.IsDark ? 1 : 0, back = ColorTranslator.ToWin32(colors.Background), text = ColorTranslator.ToWin32(colors.Text);
        _ = DwmSetWindowAttribute(Handle, 20, in dark, sizeof(int));     // DWMWA_USE_IMMERSIVE_DARK_MODE
        _ = DwmSetWindowAttribute(Handle, 35, in back, sizeof(int));     // DWMWA_CAPTION_COLOR
        _ = DwmSetWindowAttribute(Handle, 36, in text, sizeof(int));     // DWMWA_TEXT_COLOR
    }

    protected override void Dispose(bool disposing)
    {
        if (disposing) _small?.Dispose();
        base.Dispose(disposing);
    }

    [LibraryImport("dwmapi.dll")]
    private static partial int DwmSetWindowAttribute(nint window, int attribute, in int value, int size);

    [LibraryImport("user32.dll", EntryPoint = "SendMessageW")]
    private static partial nint SendMessage(nint window, int message, nint first, nint second);
}
