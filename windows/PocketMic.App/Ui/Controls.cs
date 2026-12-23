using System.Runtime.InteropServices;

namespace PocketMic.App.Ui;

/// <summary>Sizes in the design are for a scale of 100 %. This converts them for the screen the control is on.</summary>
internal static class Scaling
{
    public static int Px(this Control control, double size) => (int)Math.Round(size * control.DeviceDpi / 96);
    public static Font Font(this Control control, TextSize size, bool strong = false) => Fonts.Get(size, strong, control.DeviceDpi);

    /// <summary>The height of a wrapped text.</summary>
    public static int TextHeight(this Control control, string text, TextSize size, bool strong, int width) =>
        TextRenderer.MeasureText(text, control.Font(size, strong), new Size(width, int.MaxValue), Wrapped).Height;

    public const TextFormatFlags Wrapped = TextFormatFlags.WordBreak | TextFormatFlags.NoPadding | TextFormatFlags.NoPrefix;
    public const TextFormatFlags Line = TextFormatFlags.SingleLine | TextFormatFlags.NoPadding | TextFormatFlags.NoPrefix;
}

/// <summary>A part of the window that draws itself and knows how high it has to be.</summary>
internal abstract class Block : Control, IPart
{
    protected Block()
    {
        SetStyle(ControlStyles.OptimizedDoubleBuffer | ControlStyles.AllPaintingInWmPaint | ControlStyles.UserPaint
            | ControlStyles.ResizeRedraw, true);
        SetStyle(ControlStyles.Selectable, false);
        TabStop = false;
    }

    protected static Palette Colors => Palette.Current;

    public abstract int HeightFor(int width);

    protected override void OnPaint(PaintEventArgs e)
    {
        Shapes.Smooth(e.Graphics);
        base.OnPaint(e);
    }
}

/// <summary>A rounded area with other controls on it.</summary>
internal abstract class Card : Block
{
    protected override void OnPaintBackground(PaintEventArgs e)
    {
        e.Graphics.Clear(Colors.Background);
        Shapes.Smooth(e.Graphics);
        using var shape = Shapes.Rounded(new RectangleF(0, 0, Width, Height), this.Px(14));
        using var brush = new SolidBrush(Colors.Card);
        e.Graphics.FillPath(brush, shape);
        if (!SystemInformation.HighContrast) return;
        using var edge = Shapes.Rounded(new RectangleF(0.5f, 0.5f, Width - 1, Height - 1), this.Px(14));
        using var pen = new Pen(Colors.Outline);
        e.Graphics.DrawPath(pen, edge);
    }
}

internal enum ButtonLook { Main, Soft, Destructive, Link, Band }

/// <summary>A real Windows button that only looks different, so keyboard and screen readers work as usual.</summary>
internal sealed class MicButton : Button
{
    private const double PressedSize = 0.96;
    private readonly Transition _size;
    private bool _hover, _pressed;

    public MicButton(string text, ButtonLook look, Func<Palette, Color> behind, bool strong = false)
    {
        Strong = strong || look == ButtonLook.Main;
        Text = text;
        Look = look;
        Behind = behind;
        _size = new Transition(this, 1, PressedSize, Motion.PressMs);
        // With the standard style Windows draws its own dark buttons and ignores OnPaint.
        FlatStyle = FlatStyle.Flat;
        SetStyle(ControlStyles.UserPaint | ControlStyles.AllPaintingInWmPaint | ControlStyles.OptimizedDoubleBuffer, true);
    }

    private ButtonLook Look { get; }

    /// <summary>The colour under the round corners.</summary>
    private Func<Palette, Color> Behind { get; }

    private bool Strong { get; }

    /// <summary>The colours of the status band, for a button that lies on it.</summary>
    internal Field On { get; set { field = value; Invalidate(); } } = Palette.Current.Idle;

    private bool Round => Look is ButtonLook.Main or ButtonLook.Band;

    public override Size GetPreferredSize(Size proposedSize)
    {
        var text = TextRenderer.MeasureText(Text, this.Font(TextSize.Body, Strong), Size.Empty, TextFormatFlags.NoPadding);
        int side = this.Px(Look switch { ButtonLook.Main or ButtonLook.Band => 19, ButtonLook.Link => 6, _ => 15 });
        return new Size(text.Width + 2 * side, Math.Max(this.Px(Round ? 38 : 34), text.Height + this.Px(8)));
    }

    protected override void OnMouseEnter(EventArgs e) { _hover = true; base.OnMouseEnter(e); Invalidate(); }
    protected override void OnMouseLeave(EventArgs e) { _hover = false; base.OnMouseLeave(e); Invalidate(); }

    // The look follows the finger. The click itself is the normal one of Windows and never waits for it.
    protected override void OnMouseDown(MouseEventArgs e) { if (e.Button == MouseButtons.Left) Press(true); base.OnMouseDown(e); }
    protected override void OnMouseUp(MouseEventArgs e) { Press(false); base.OnMouseUp(e); }
    protected override void OnMouseCaptureChanged(EventArgs e) { if (!Capture) Press(false); base.OnMouseCaptureChanged(e); }
    protected override void OnKeyDown(KeyEventArgs e) { if (e.KeyCode == Keys.Space) Press(true); base.OnKeyDown(e); }
    protected override void OnKeyUp(KeyEventArgs e) { if (e.KeyCode == Keys.Space) Press(false); base.OnKeyUp(e); }
    protected override void OnLostFocus(EventArgs e) { Press(false); base.OnLostFocus(e); }
    protected override void OnEnabledChanged(EventArgs e) { Press(false); base.OnEnabledChanged(e); }

    private void Press(bool down)
    {
        if (_pressed == down) return;
        _pressed = down;
        _size.GoTo(down ? PressedSize : 1);
        Invalidate();
    }

    protected override void OnPaint(PaintEventArgs e)
    {
        Color behind = Look == ButtonLook.Band ? On.Back : Behind(Palette.Current);
        double size = _size.Value;
        e.Graphics.Clear(behind);
        // The band changes its colour slowly. Then so does the space around the button.
        if (Look == ButtonLook.Band && Parent is StatusBand band) e.Graphics.Clear(behind = band.Shown);
        if (size == 1) DrawButton(e.Graphics, behind);
        else Shapes.Scaled(e.Graphics, ClientRectangle, size, 1, behind, g => DrawButton(g, behind));
    }

    private void DrawButton(Graphics g, Color behind)
    {
        var colors = Palette.Current;
        Shapes.Smooth(g);
        var (back, text) = Look switch
        {
            ButtonLook.Main => (colors.Action, colors.OnAction),
            ButtonLook.Band => (On.Text, On.Back),
            ButtonLook.Destructive => (colors.Raised, colors.Destructive),
            ButtonLook.Link => (behind, colors.Text),
            _ => (colors.Raised, colors.Text),
        };
        if (_hover && !_pressed && Enabled && !SystemInformation.HighContrast)
        {
            text = Palette.Brighter(text);
            if (Look != ButtonLook.Link) back = Palette.Brighter(back);
        }
        if (!Enabled) (back, text) = (Palette.Mix(behind, back, 0.55), Palette.Mix(behind, text, 0.55));

        var area = new RectangleF(0, 0, Width, Height);
        float radius = this.Px(Round ? 20 : 8);
        if (Look != ButtonLook.Link)
        {
            using var shape = Shapes.Rounded(area, radius);
            using var brush = new SolidBrush(back);
            g.FillPath(brush, shape);
        }
        if (SystemInformation.HighContrast || (Focused && ShowFocusCues))
        {
            float line = Focused ? this.Px(2) : 1;
            area.Inflate(-line / 2, -line / 2);
            using var edge = Shapes.Rounded(area, radius);
            using var pen = new Pen(Round && Focused ? colors.Signal : colors.Text, line);
            g.DrawPath(pen, edge);
        }

        var font = this.Font(TextSize.Body, Strong);
        var flags = TextFormatFlags.HorizontalCenter | TextFormatFlags.VerticalCenter | TextFormatFlags.SingleLine | TextFormatFlags.NoPadding;
        if (!ShowKeyboardCues) flags |= TextFormatFlags.HidePrefix;
        TextRenderer.DrawText(g, Text, font, ClientRectangle, text, flags);
        if (Look != ButtonLook.Link) return;
        var words = TextRenderer.MeasureText(g, Text, font, Size.Empty, TextFormatFlags.NoPadding);
        using var under = new SolidBrush(colors.Outline);
        g.FillRectangle(under, (Width - words.Width) / 2, (Height + words.Height) / 2 - 1, words.Width, Math.Max(1, this.Px(1)));
    }

    protected override void Dispose(bool disposing)
    {
        if (disposing) _size.Dispose();
        base.Dispose(disposing);
    }
}

/// <summary>
/// The Windows slider with the look of the design. Mouse, keyboard and screen readers use the
/// original control. Only the drawing is ours, at the places that Windows reports.
/// </summary>
internal sealed partial class MicSlider : TrackBar
{
    public MicSlider()
    {
        AutoSize = false;
        TickStyle = TickStyle.None;
        SetStyle(ControlStyles.UserPaint | ControlStyles.AllPaintingInWmPaint | ControlStyles.OptimizedDoubleBuffer, true);
    }

    protected override void OnValueChanged(EventArgs e) { base.OnValueChanged(e); Invalidate(); }
    protected override void OnGotFocus(EventArgs e) { base.OnGotFocus(e); Invalidate(); }
    protected override void OnLostFocus(EventArgs e) { base.OnLostFocus(e); Invalidate(); }
    protected override void OnMouseMove(MouseEventArgs e) { base.OnMouseMove(e); if (e.Button != MouseButtons.None) Invalidate(); }

    protected override void OnPaint(PaintEventArgs e)
    {
        const int getThumb = 0x0400 + 25;                    // TBM_GETTHUMBRECT
        SendMessage(Handle, getThumb, 0, out Edges thumb);
        var colors = Palette.Current;
        var g = e.Graphics;
        g.Clear(colors.Card);
        Shapes.Smooth(g);

        float middle = (thumb.Left + thumb.Right) / 2f, y = Height / 2f, thick = this.Px(6), knob = this.Px(15);
        var track = new RectangleF(this.Px(1), y - thick / 2, Width - this.Px(2), thick);
        using (var shape = Shapes.Rounded(track, thick / 2))
        {
            using var rest = new SolidBrush(colors.Raised);
            using var edge = new Pen(Palette.Mix(colors.Raised, colors.Outline, 0.6));
            g.FillPath(rest, shape);
            g.DrawPath(edge, shape);
        }
        using var bright = new SolidBrush(colors.Action);
        using (var shape = Shapes.Rounded(track with { Width = Math.Max(thick, middle - track.X) }, thick / 2)) g.FillPath(bright, shape);
        g.FillEllipse(bright, middle - knob / 2, y - knob / 2, knob, knob);
        if (!Focused || !ShowFocusCues) return;
        using var ring = new Pen(colors.Signal, this.Px(2));
        float size = knob + this.Px(6);
        g.DrawEllipse(ring, middle - size / 2, y - size / 2, size, size);
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct Edges { public int Left, Top, Right, Bottom; }

    [LibraryImport("user32.dll", EntryPoint = "SendMessageW")]
    private static partial nint SendMessage(nint window, int message, nint first, out Edges area);
}
