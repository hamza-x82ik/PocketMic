using System.Runtime.InteropServices;

namespace PocketMic.App.Ui;

/// <summary>
/// A normal Windows window with the colours of the design. The title bar is the real one, so
/// moving, minimising, closing and all system shortcuts work as in every other program.
/// </summary>
internal partial class MicWindow : Form
{
    /// <summary>The width of the design.</summary>
    public const int ContentWidth = 540;
    private readonly DialogHost _dialogs = new() { Dock = DockStyle.Fill, Visible = false };
    private Icon? _small;
    private string _state = "";
    private Page _page;
    private Control? _focusBefore;

    public MicWindow()
    {
        Text = "PocketMic";
        AutoScaleMode = AutoScaleMode.None;                  // every part calculates its own size
        FormBorderStyle = FormBorderStyle.Sizable;
        MaximizeBox = false;
        StartPosition = FormStartPosition.CenterScreen;
        Icon = Icons.App;
        BackColor = Palette.Current.Background;
        _page = View;
        Pairing.Visible = false;
        foreach (Page page in new Page[] { View, Pairing })
        {
            page.Dock = DockStyle.Fill;
            page.Resized += () => { if (page == _page) FitHeight(); };
        }
        Controls.AddRange([_dialogs, View, Pairing]);
    }

    public MainView View { get; } = new();
    public PairPage Pairing { get; } = new();
    public bool PairingOpen => _page == Pairing;
    public Dialog? OpenDialog => _dialogs.Current;

    public void ShowPage(Page page)
    {
        if (_page == page) return;
        (_page.Visible, page.Visible) = (false, OpenDialog is null);
        _page = page;
        CancelButton = PairingOpen ? Pairing.Cancel : null;
        FitHeight();
        if (OpenDialog is null) SelectNextControl(null, true, true, true, false);
        ShowBehind();
    }

    /// <summary>
    /// Covers the window with a dialog, or shows the window again for null. The page behind it
    /// is really hidden, so neither the Tab key nor a screen reader can get to it.
    /// </summary>
    public void Ask(Dialog? dialog)
    {
        if (dialog is not null && OpenDialog is null) _focusBefore = ActiveControl;
        _dialogs.Put(dialog);
        if (dialog is null)
        {
            _page.Visible = true;
            _dialogs.Visible = false;
            AcceptButton = null;
            CancelButton = PairingOpen ? Pairing.Cancel : null;
            FitHeight();
            if (_focusBefore is { CanSelect: true } before) before.Select();
            return;
        }
        _dialogs.Visible = true;
        FitHeight();
        ShowBehind();
        (AcceptButton, CancelButton) = (dialog.Default, dialog.Cancel);
        dialog.DefaultChanged += () => { if (OpenDialog == dialog) AcceptButton = dialog.Default; };
        (dialog.First ?? dialog.Cancel).Select();
    }

    /// <summary>Takes a new picture of the page behind the dialog. It is needed after every change.</summary>
    public void ShowBehind()
    {
        if (OpenDialog is null || ClientSize.Width <= 0 || ClientSize.Height <= 0) return;
        // The dialog lies on top, so the page does not become visible here.
        _page.Bounds = ClientRectangle;
        _page.Visible = true;
        var picture = new Bitmap(ClientSize.Width, ClientSize.Height);
        _page.DrawToBitmap(picture, ClientRectangle);
        _page.Visible = false;
        _dialogs.ShowBehind(picture);
    }

    protected override void OnClientSizeChanged(EventArgs e)
    {
        base.OnClientSizeChanged(e);
        if (IsHandleCreated) ShowBehind();
    }

    /// <summary>As high as the contents, but never higher than the screen allows. Then the contents scroll.</summary>
    public void FitHeight()
    {
        int width = this.Px(ContentWidth);
        var frame = Size - ClientSize;
        var screen = Screen.FromControl(this).WorkingArea;
        int content = Math.Max(_page.HeightFor(width), OpenDialog is null ? 0 : _dialogs.NeededHeight);
        int height = Math.Min(content + frame.Height, screen.Height);
        if (height != Height || ClientSize.Width != width)
        {
            MinimumSize = MaximumSize = Size.Empty;
            ClientSize = new Size(width, height - frame.Height);
            MinimumSize = new Size(Width, Math.Min(this.Px(320), height));
            MaximumSize = new Size(Width, screen.Height);
        }
        // The window grows downwards. Its end must not leave the screen.
        if (IsHandleCreated && Bottom > screen.Bottom) Top = Math.Max(screen.Top, screen.Bottom - Height);
    }

    /// <param name="state">waiting, live, muted or problem.</param>
    public void ShowState(string state)
    {
        if (_state == state) return;
        _state = state;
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
        _state = "";                                         // the small icon needs a new size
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
