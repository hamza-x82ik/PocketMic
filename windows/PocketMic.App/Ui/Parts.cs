namespace PocketMic.App.Ui;

/// <summary>A part that knows how high it has to be for a given width.</summary>
internal interface IPart
{
    int HeightFor(int width);
}

/// <summary>Parts below each other, on a plain or a rounded background.</summary>
internal class Stack : Block
{
    private readonly HashSet<Control> _hidden = [];

    /// <summary>The colour of the area.</summary>
    public Func<Palette, Color> Fill { get; init; } = c => c.Background;

    /// <summary>The colour behind round corners.</summary>
    public Func<Palette, Color> Behind { get; init; } = c => c.Background;
    public double Corner { get; init; }
    public double Gap { get; init; } = 14;
    public Padding Inside { get; init; } = Padding.Empty;

    /// <summary>Puts the parts in the middle if there is more space than they need.</summary>
    public bool Middle { get; set; }

    /// <param name="parts">Every one has to be an <see cref="IPart"/>.</param>
    public Stack Add(params Control[] parts)
    {
        Controls.AddRange(parts);
        return this;
    }

    public void SetShown(Control part, bool shown)
    {
        if (shown ? !_hidden.Remove(part) : !_hidden.Add(part)) return;
        part.Visible = shown;
        PerformLayout();
    }

    private IEnumerable<Control> Parts => Controls.Cast<Control>().Where(p => !_hidden.Contains(p));

    private int Arrange(int width, bool apply)
    {
        int x = this.Px(Inside.Left), y = this.Px(Inside.Top), inner = width - x - this.Px(Inside.Right), gap = 0;
        foreach (var part in Parts)
        {
            y += gap;
            int height = ((IPart)part).HeightFor(inner);
            if (apply) part.SetBounds(x, y, inner, height);
            y += height;
            gap = this.Px(Gap);
        }
        return y + this.Px(Inside.Bottom);
    }

    public override int HeightFor(int width) => Arrange(width, false);

    protected override void OnLayout(LayoutEventArgs e)
    {
        base.OnLayout(e);
        Arrange(Width, true);
        if (!Middle) return;
        int above = (Height - HeightFor(Width)) / 2;
        foreach (Control part in Controls) part.Top += above;
    }

    protected override void OnPaintBackground(PaintEventArgs e)
    {
        e.Graphics.Clear((Corner > 0 ? Behind : Fill)(Colors));
        if (Corner <= 0) return;
        Shapes.Smooth(e.Graphics);
        using var shape = Shapes.Rounded(new RectangleF(0, 0, Width, Height), this.Px(Corner));
        using var brush = new SolidBrush(Fill(Colors));
        e.Graphics.FillPath(brush, shape);
    }
}

/// <summary>A text that wraps. Words between two pairs of stars are bold: "choose **Start**".</summary>
internal sealed class Words : Block
{
    private readonly TextSize _size;
    private readonly bool _strong;
    private string _text;

    public Words(string text, TextSize size = TextSize.Body, bool strong = false)
    {
        (_text, _size, _strong) = (text, size, strong);
        AccessibleRole = AccessibleRole.StaticText;
        AccessibleName = text.Replace("**", "");
    }

    public Func<Palette, Color> Ink { get; init; } = c => c.Text;
    public Func<Palette, Color> Behind { get; init; } = c => c.Background;
    public Glyph? Icon { get; init; }
    public Func<Palette, Color>? IconInk { get; init; }

    public static Words Quiet(string text, Func<Palette, Color>? behind = null) =>
        new(text, TextSize.Supporting) { Ink = c => c.Secondary, Behind = behind ?? (c => c.Background) };

    public void Say(string text)
    {
        if (_text == text) return;
        _text = text;
        AccessibleName = text.Replace("**", "");
        Invalidate();
    }

    private int IconSpace => Icon is null ? 0 : this.Px(_size == TextSize.Title ? 30 : 25);

    public override int HeightFor(int width) => Arrange(width - IconSpace, null, Color.Empty);

    protected override void OnPaint(PaintEventArgs e)
    {
        base.OnPaint(e);
        e.Graphics.Clear(Behind(Colors));
        int line = this.Font(_size, _strong).Height;
        if (Icon is { } icon)
        {
            int size = this.Px(_size == TextSize.Title ? 22 : 18);
            Shapes.Draw(e.Graphics, icon, new RectangleF(0, (line - size) / 2f, size, size), (IconInk ?? Ink)(Colors));
        }
        Arrange(Width - IconSpace, e.Graphics, Ink(Colors));
    }

    /// <summary>Puts one word after the other. Draws them if there is something to draw on. Returns the height.</summary>
    private int Arrange(int width, Graphics? g, Color ink)
    {
        if (!_text.Contains("**"))
        {
            if (g is not null) TextRenderer.DrawText(g, _text, this.Font(_size, _strong), new Rectangle(IconSpace, 0, width, Height), ink, Scaling.Wrapped);
            return this.TextHeight(_text, _size, _strong, width);
        }
        int x = 0, y = 0, line = this.Font(_size, _strong).Height;
        int space = Measure("a b") - Measure("ab");
        bool strong = _strong, first = true;
        foreach (string part in _text.Split("**"))
        {
            string[] words = part.Split(' ');
            for (int i = 0; i < words.Length; i++)
            {
                if (i > 0) x += space;
                if (words[i].Length == 0) continue;
                int wide = TextRenderer.MeasureText(words[i], this.Font(_size, strong), Size.Empty, Scaling.Line).Width;
                if (x + wide > width && !first && (i > 0 || char.IsLetterOrDigit(words[i][0]))) (x, y) = (0, y + line);
                if (g is not null) TextRenderer.DrawText(g, words[i], this.Font(_size, strong), new Point(IconSpace + x, y), ink, Scaling.Line);
                x += wide;
                first = false;
            }
            strong = !strong;
        }
        return y + line;

        int Measure(string text) => TextRenderer.MeasureText(text, this.Font(_size, _strong), Size.Empty, Scaling.Line).Width;
    }
}

/// <summary>Buttons next to each other, in several lines if they do not fit.</summary>
internal sealed class ButtonRow : Block
{
    private readonly bool _right;
    private readonly HashSet<Control> _hidden = [];

    /// <param name="right">Dialogs have their buttons on the right.</param>
    public ButtonRow(bool right, params MicButton[] buttons)
    {
        _right = right;
        Controls.AddRange(buttons);
    }

    public Func<Palette, Color> Behind { get; init; } = c => c.Background;

    public void SetShown(MicButton button, bool shown)
    {
        if (shown ? _hidden.Remove(button) : _hidden.Add(button)) button.Visible = shown;
    }

    private int Arrange(int width, bool apply)
    {
        int gap = this.Px(8), y = 0;
        var line = new List<(Control Button, Size Size)>();
        void EndLine()
        {
            if (line.Count == 0) return;
            int height = line.Max(b => b.Size.Height), x = _right ? width - line.Sum(b => b.Size.Width) - gap * (line.Count - 1) : 0;
            foreach (var (button, size) in line)
            {
                if (apply) button.SetBounds(x, y + (height - size.Height) / 2, size.Width, size.Height);
                x += size.Width + gap;
            }
            y += height + gap;
            line.Clear();
        }
        foreach (Control button in Controls)
        {
            if (_hidden.Contains(button)) continue;
            var size = button.GetPreferredSize(default);
            if (line.Count > 0 && line.Sum(b => b.Size.Width + gap) + size.Width > width) EndLine();
            line.Add((button, size));
        }
        EndLine();
        return Math.Max(0, y - gap);
    }

    public override int HeightFor(int width) => Arrange(width, false);
    protected override void OnLayout(LayoutEventArgs e) { base.OnLayout(e); Arrange(Width, true); }
    protected override void OnPaintBackground(PaintEventArgs e) => e.Graphics.Clear(Behind(Colors));
}

/// <summary>Shows that something is running. It never pretends to know how much is left.</summary>
internal sealed class Stripe : Block
{
    private readonly System.Windows.Forms.Timer _timer = new() { Interval = 15 };
    private readonly double _start = Motion.Now();

    public Stripe()
    {
        AccessibleRole = AccessibleRole.ProgressBar;
        AccessibleName = "Working";
        _timer.Tick += (_, _) => Invalidate();
        if (!Motion.Reduced) _timer.Start();
    }

    public override int HeightFor(int width) => this.Px(6);

    protected override void OnPaint(PaintEventArgs e)
    {
        base.OnPaint(e);
        var g = e.Graphics;
        g.Clear(Colors.Card);
        using var shape = Shapes.Rounded(new RectangleF(0, 0, Width, Height), Height / 2f);
        using var rest = new SolidBrush(Colors.Raised);
        using var bright = new SolidBrush(Colors.Action);
        g.FillPath(rest, shape);
        // The bar is 40 percent wide and travels from outside on the left to outside on the right.
        double way = Motion.Reduced ? 0 : (Motion.Now() - _start) % Motion.ProgressMs / Motion.ProgressMs * 3.5 - 1;
        float width = Width * 0.4f;
        g.SetClip(shape);
        g.FillRectangle(bright, (float)(width * way), 0, width, Height);
    }

    protected override void Dispose(bool disposing)
    {
        if (disposing) _timer.Dispose();
        base.Dispose(disposing);
    }
}

/// <param name="Fixed">Uses letters of equal width, for addresses and codes.</param>
internal sealed record Reading(string Name, string Value, bool Fixed = false, bool Large = false, bool Quiet = false);

/// <summary>Names on the left and values on the right.</summary>
internal sealed class Readings : Block
{
    private IReadOnlyList<Reading> _rows = [];

    public Readings() => AccessibleRole = AccessibleRole.StaticText;

    /// <summary>Returns true if the height may have changed.</summary>
    public bool Show(IReadOnlyList<Reading> rows)
    {
        if (rows.SequenceEqual(_rows)) return false;
        int before = Width > 0 ? HeightFor(Width) : 0;
        _rows = rows;
        AccessibleName = string.Join(". ", rows.Select(r => $"{r.Name} {r.Value}".Trim()));
        Invalidate();
        return Width > 0 && HeightFor(Width) != before;
    }

    private Font FontOf(Reading row) =>
        row.Large ? Fonts.Fixed(TextSize.Title, true, DeviceDpi) : row.Fixed ? Fonts.Fixed(TextSize.Supporting, false, DeviceDpi) : this.Font(TextSize.Supporting);

    private int NameWidth => _rows.Count == 0 ? 0 : _rows.Max(r => TextRenderer.MeasureText(r.Name, this.Font(TextSize.Supporting), Size.Empty, Scaling.Line).Width);

    private int HeightOf(Reading row, int width) => Math.Max(this.Font(TextSize.Supporting).Height,
        TextRenderer.MeasureText(row.Value, FontOf(row), new Size(width, int.MaxValue), Scaling.Wrapped).Height) + this.Px(4);

    public override int HeightFor(int width)
    {
        int room = width - NameWidth - this.Px(14);
        return _rows.Sum(r => HeightOf(r, room));
    }

    protected override void OnPaint(PaintEventArgs e)
    {
        base.OnPaint(e);
        e.Graphics.Clear(Colors.Background);
        int names = NameWidth, x = names + this.Px(14), y = 0;
        foreach (var row in _rows)
        {
            int height = HeightOf(row, Width - x);
            TextRenderer.DrawText(e.Graphics, row.Name, this.Font(TextSize.Supporting), new Point(0, y), Colors.Secondary, Scaling.Line);
            TextRenderer.DrawText(e.Graphics, row.Value, FontOf(row), new Rectangle(x, y, Width - x, height),
                row.Quiet ? Colors.Secondary : Colors.Text, Scaling.Wrapped | TextFormatFlags.Right);
            y += height;
        }
    }
}

/// <summary>One choice of several. Windows handles the arrow keys and tells screen readers "2 of 4".</summary>
internal sealed class OptionRow : RadioButton, IPart
{
    private readonly string _hint;
    private bool _hover;

    public OptionRow(string name, string hint)
    {
        (Text, _hint) = (name, hint);
        AccessibleName = name;
        AccessibleDescription = hint;
        FlatStyle = FlatStyle.Flat;
        SetStyle(ControlStyles.UserPaint | ControlStyles.AllPaintingInWmPaint | ControlStyles.OptimizedDoubleBuffer | ControlStyles.ResizeRedraw, true);
    }

    private int TextLeft => this.Px(12 + 20 + 12);
    private int TextWidth(int width) => width - TextLeft - this.Px(12);

    public int HeightFor(int width) => 2 * this.Px(11)
        + this.TextHeight(Text, TextSize.Body, false, TextWidth(width)) + this.TextHeight(_hint, TextSize.Supporting, false, TextWidth(width));

    protected override void OnMouseEnter(EventArgs e) { _hover = true; base.OnMouseEnter(e); Invalidate(); }
    protected override void OnMouseLeave(EventArgs e) { _hover = false; base.OnMouseLeave(e); Invalidate(); }
    protected override void OnCheckedChanged(EventArgs e) { base.OnCheckedChanged(e); Invalidate(); }

    protected override void OnPaint(PaintEventArgs e)
    {
        var g = e.Graphics;
        var colors = Palette.Current;
        g.Clear(colors.Card);
        Shapes.Smooth(g);
        // A row does not shrink under the mouse like a button. It only gets darker, as in the design.
        bool pressed = _hover && Capture && MouseButtons == MouseButtons.Left;
        Color back = pressed ? Palette.Mix(colors.Raised, Color.Black, 0.14) : _hover ? colors.Raised : colors.Card;
        float line = Checked ? 2.5f * DeviceDpi / 96 : Math.Max(1, this.Px(1));
        var area = new RectangleF(line / 2, line / 2, Width - line, Height - line);
        using (var shape = Shapes.Rounded(area, this.Px(8)))
        {
            using var fill = new SolidBrush(back);
            using var edge = new Pen(Checked ? colors.Action : colors.Line, line);
            g.FillPath(fill, shape);
            g.DrawPath(edge, shape);
        }
        float size = this.Px(20), ring = this.Px(Checked ? 6 : 2);
        var circle = new RectangleF(this.Px(12) + ring / 2, (Height - size) / 2 + ring / 2, size - ring, size - ring);
        using (var pen = new Pen(Checked ? colors.Action : colors.Outline, ring)) g.DrawEllipse(pen, circle);
        if (Focused && ShowFocusCues)
        {
            using var pen = new Pen(colors.Signal, this.Px(2));
            using var shape = Shapes.Rounded(RectangleF.Inflate(area, -this.Px(3), -this.Px(3)), this.Px(6));
            g.DrawPath(pen, shape);
        }
        int width = TextWidth(Width), name = this.TextHeight(Text, TextSize.Body, false, width), y = this.Px(11);
        TextRenderer.DrawText(g, Text, this.Font(TextSize.Body), new Rectangle(TextLeft, y, width, name), colors.Text, Scaling.Wrapped);
        TextRenderer.DrawText(g, _hint, this.Font(TextSize.Supporting), new Rectangle(TextLeft, y + name, width, Height), colors.Secondary, Scaling.Wrapped);
    }
}

/// <summary>Something to be careful about: a yellow sign, a bold line and an explanation.</summary>
internal static class Note
{
    public static Stack Make(string title, string text, Func<Palette, Color> fill, Func<Palette, Color> behind) =>
        new Stack { Fill = fill, Behind = behind, Corner = 8, Gap = 6, Inside = new Padding(14, 12, 14, 12) }.Add(
            new Words(title, TextSize.Supporting, true) { Icon = Glyph.Warning, IconInk = c => c.Warning, Behind = fill },
            new Words(text, TextSize.Supporting) { Behind = fill });
}
