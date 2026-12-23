using System.Windows.Forms.Automation;
using PocketMic.Core.Audio;
using PocketMic.Core.Server;

namespace PocketMic.App.Ui;

/// <summary>Everything the main window shows, as plain values.</summary>
/// <param name="Output">Name of the chosen sound output, for example "CABLE Input".</param>
internal sealed record MainFacts(ReceiverState State, string Phone, bool Bluetooth, string Output, int BoostDb)
{
    public Mood Mood => State switch { ReceiverState.Live => Mood.Live, ReceiverState.Muted => Mood.Muted, _ => Mood.Idle };
    public string Transport => Bluetooth ? "Bluetooth" : "Wi-Fi";

    public string Title => State switch { ReceiverState.Live => "Live", ReceiverState.Muted => "Muted", _ => $"Waiting for {Phone}" };

    public string Detail => State switch
    {
        ReceiverState.Live => $"Receiving {Phone} over {Transport}.",
        ReceiverState.Muted => $"{Phone} is connected and muted. Unmute on the phone.",
        _ => "Tap Start on your phone.",
    };
}

/// <summary>
/// The contents of the main window. It gets values and reports clicks. It knows neither the
/// server nor the sound device, so the preview program can show it with sample values.
/// </summary>
internal sealed class MainView : ScrollableControl
{
    private readonly StatusBand _status = new();
    private readonly PathCard _path = new();
    private readonly BoostCard _boost = new();
    private readonly ActionRow _actions = new();
    private readonly MeterBallistics _fromPhone = new(), _sent = new();
    private double _waited;
    private float _loudest;

    public MainView()
    {
        AutoScroll = true;
        SetStyle(ControlStyles.OptimizedDoubleBuffer, true);
        // Also the order of the Tab key.
        Controls.AddRange([_status, _path, _boost, _actions]);
    }

    public MicButton PairAgain => _path.PairAgain;
    public MicButton ChangeOutput => _path.ChangeOutput;
    public MicButton Test => _actions.Test;
    public MicButton Diagnostics => _actions.Diagnostics;
    public MicButton Forget => _actions.Forget;
    public MicSlider Boost => _boost.Slider;

    public void Show(MainFacts facts)
    {
        BackColor = Palette.Current.Background;
        _status.Show(facts);
        _path.Show(facts);
        _boost.Show(facts);
        _actions.Show(facts);
        PerformLayout();
    }

    /// <param name="level">What the pipeline measured: the sound that went to the output.</param>
    public void ShowLevel(AudioLevel level, double boostDb, double seconds)
    {
        // Without animations in Windows the meters move only twice a second. Silence still shows at once.
        _waited += seconds;
        _loudest = Math.Max(_loudest, level.Peak);
        if (Motion.Reduced && _waited < 0.5 && level.Peak > 0) return;
        _sent.Step(AudioLevel.ToDb(_loudest), _waited);
        _fromPhone.Step(MeterBallistics.BeforeBoostDb(_loudest, boostDb), _waited);
        (_waited, _loudest) = (0, 0);
        _status.ShowLevel(_fromPhone);
        _boost.ShowLevel(_sent);
    }

    /// <summary>The height that shows everything without scrolling.</summary>
    public int HeightFor(int width) =>
        Blocks().Sum(b => b.Top + b.Block.HeightFor(width - 2 * b.Side)) + this.Px(12);

    private IEnumerable<(Block Block, int Top, int Side)> Blocks()
    {
        int gap = this.Px(10), side = this.Px(14);
        yield return (_status, 0, 0);
        yield return (_path, gap, side);
        yield return (_boost, gap, side);
        yield return (_actions, this.Px(12), side);
    }

    protected override void OnLayout(LayoutEventArgs e)
    {
        AutoScrollMinSize = new Size(0, HeightFor(ClientSize.Width));
        int width = ClientSize.Width, y = AutoScrollPosition.Y;
        foreach (var (block, top, side) in Blocks())
        {
            y += top;
            block.SetBounds(side, y, width - 2 * side, block.HeightFor(width - 2 * side));
            y += block.Height;
        }
        base.OnLayout(e);
    }
}

/// <summary>The coloured area at the top: one large word, one sentence and the level from the phone.</summary>
internal sealed class StatusBand : Block
{
    private readonly Transition _arrival;                    // 0 = the status just changed, 1 = settled
    private MeterBallistics _meter = new();
    private MainFacts? _facts;
    private Color _from;
    private bool _tooLoud;

    public StatusBand()
    {
        _arrival = new Transition(this, 1, 0, Motion.StatusMs);
        AccessibleRole = AccessibleRole.StaticText;
    }

    public void Show(MainFacts facts)
    {
        if (facts == _facts) return;
        bool newStatus = _facts is not null && _facts.Title != facts.Title;
        // Only a new colour moves. New words on the same colour simply appear.
        if (_facts is not null && _facts.Mood != facts.Mood)
        {
            _from = Colors.Of(_facts.Mood).Back;
            _arrival.Run(0, 1);
        }
        _facts = facts;
        AccessibleName = $"{facts.Title}. {facts.Detail}";
        // Screen readers say the new status, but never the level.
        if (newStatus)
            AccessibilityObject.RaiseAutomationNotification(
                AutomationNotificationKind.ActionCompleted, AutomationNotificationProcessing.MostRecent, AccessibleName);
        Invalidate();
    }

    public void ShowLevel(MeterBallistics meter)
    {
        _meter = meter;
        if (_tooLoud == meter.TooLoud) Invalidate(Bar(Width));
        else Invalidate();
        _tooLoud = meter.TooLoud;
    }

    private int Inner(int width) => width - 2 * this.Px(26);
    private int TitleHeight(int width) => this.TextHeight(_facts?.Title ?? "", TextSize.Status, true, Inner(width)) - this.Px(8);
    private int DetailHeight(int width) => this.TextHeight(_facts?.Detail ?? "", TextSize.Body, false, Inner(width)) + this.Px(1);
    private Rectangle Bar(int width) =>
        new(this.Px(26), this.Px(22 + 4 + 14) + TitleHeight(width) + DetailHeight(width), Inner(width), this.Px(16));

    public override int HeightFor(int width) => Bar(width).Bottom + this.Px(5 + 22) + this.Font(TextSize.Supporting).Height;

    protected override void OnPaint(PaintEventArgs e)
    {
        base.OnPaint(e);
        if (_facts is null) return;
        var g = e.Graphics;
        var field = Colors.Of(_facts.Mood);
        double settled = _arrival.Value;
        Color back = settled < 1 ? Palette.Mix(_from, field.Back, settled) : field.Back;
        g.Clear(back);

        int x = this.Px(26), y = this.Px(22), width = Inner(Width);
        // The word grows from 94 to 100 percent while it fades in. The sentence below stays still.
        var word = new Rectangle(x - this.Px(2), y - this.Px(4), width + this.Px(2), TitleHeight(Width) + this.Px(8));
        void Word(Graphics to, Point at) => TextRenderer.DrawText(
            to, _facts.Title, this.Font(TextSize.Status, true), new Rectangle(at, word.Size), field.Text, Scaling.Wrapped);
        if (settled < 1) Shapes.Scaled(g, word, 0.94 + 0.06 * settled, 0.2 + 0.8 * settled, back, to => Word(to, Point.Empty));
        else Word(g, word.Location);
        y += TitleHeight(Width) + this.Px(4);
        TextRenderer.DrawText(g, _facts.Detail, this.Font(TextSize.Body), new Rectangle(x, y, width, Height), field.Text, Scaling.Wrapped);

        var bar = Bar(Width);
        MeterDrawing.Bar(g, bar, _meter, Color.FromArgb(56, field.Text), _meter.NearClipping ? Colors.NearClipping : Colors.Meter,
            field.Text, DeviceDpi / 96.0);
        var label = new Rectangle(x, bar.Bottom + this.Px(5), width, this.Font(TextSize.Supporting).Height);
        TextRenderer.DrawText(g, $"From {_facts.Phone}", this.Font(TextSize.Supporting), label, field.Text, Scaling.Line | TextFormatFlags.EndEllipsis);
        string note = _facts.State == ReceiverState.Waiting ? "No signal" : _meter.TooLoud ? "Too loud" : "";
        TextRenderer.DrawText(g, note, this.Font(TextSize.Supporting, _meter.TooLoud), label, field.Text, Scaling.Line | TextFormatFlags.Right);
    }

    protected override void Dispose(bool disposing)
    {
        if (disposing) _arrival.Dispose();
        base.Dispose(disposing);
    }
}

/// <summary>How one station on the way of the sound is drawn.</summary>
internal enum NodeLook { Off, Flowing, Ready, Muted, Problem }

/// <summary>The way of the sound: phone, connection, cable, call app.</summary>
internal sealed class PathCard : Card
{
    private readonly PathRow _phone = new(Glyph.Phone), _link = new(Glyph.Wifi), _cable = new(Glyph.Cable), _app = new(Glyph.CallApp);

    public PathCard()
    {
        AccessibleRole = AccessibleRole.Grouping;
        AccessibleName = "The way of your sound";
        _phone.Add(PairAgain);
        _cable.Add(ChangeOutput);
        Controls.AddRange([_phone, _link, _cable, _app]);
    }

    public MicButton PairAgain { get; } = new("&Pair again", ButtonLook.Link, c => c.Card);
    public MicButton ChangeOutput { get; } = new("&Change", ButtonLook.Soft, c => c.Card) { AccessibleName = "Change sound output" };

    public void Show(MainFacts facts)
    {
        bool live = facts.State == ReceiverState.Live, muted = facts.State == ReceiverState.Muted, connected = live || muted;
        var flow = live ? NodeLook.Flowing : NodeLook.Off;
        _phone.Show(muted ? NodeLook.Muted : flow, facts.Phone, muted ? "Muted on the phone" : live ? "Sending" : "Start is on the phone", soundLeaves: live, first: true);
        _link.ShowIcon(connected && facts.Bluetooth ? Glyph.Bluetooth : Glyph.Wifi);
        _link.Show(muted ? NodeLook.Ready : flow, connected ? facts.Transport : "Wi-Fi and Bluetooth",
            connected ? "Connected, encrypted" : "Listening for your phone", soundArrives: live, soundLeaves: live);
        _cable.Show(flow, facts.Output, "Sound output, a separate virtual cable", soundArrives: live);
        _app.Show(NodeLook.Off, "Your call app", "Set its microphone to CABLE Output. PocketMic can\u2019t check it.", last: true, strong: "CABLE Output");
        _phone.ShowButton(!connected);
        PerformLayout();
        Invalidate(true);
    }

    private IEnumerable<PathRow> Rows => Controls.Cast<PathRow>();

    public override int HeightFor(int width) => Rows.Sum(r => r.HeightFor(width - 2 * this.Px(16))) + 2 * this.Px(6);

    protected override void OnLayout(LayoutEventArgs e)
    {
        int side = this.Px(16), y = this.Px(6);
        foreach (var row in Rows)
        {
            row.SetBounds(side, y, Width - 2 * side, row.HeightFor(Width - 2 * side));
            y = row.Bottom;
        }
        base.OnLayout(e);
    }
}

/// <summary>One station. A screen reader reads it as one sentence.</summary>
internal sealed class PathRow : Block
{
    private NodeLook _look;
    private string _name = "", _detail = "", _strong = "";
    private bool _first, _last, _soundArrives, _soundLeaves;
    private Glyph _icon;
    private MicButton? _button;
    private bool _buttonShown = true;

    public PathRow(Glyph icon)
    {
        _icon = icon;
        AccessibleRole = AccessibleRole.StaticText;
    }

    public void ShowIcon(Glyph icon) => _icon = icon;

    public void Add(MicButton button) => Controls.Add(_button = button);

    public void ShowButton(bool shown)
    {
        _buttonShown = shown;
        if (_button is not null) _button.Visible = shown;
    }

    public void Show(NodeLook look, string name, string detail, bool soundArrives = false, bool soundLeaves = false, bool first = false, bool last = false,
        string strong = "")
    {
        (_look, _name, _detail, _strong) = (look, name, detail, strong);
        (_soundArrives, _soundLeaves, _first, _last) = (soundArrives, soundLeaves, first, last);
        AccessibleName = $"{name}, {detail}";
    }

    private int TextWidth(int width) =>
        width - this.Px(34 + 12) - (_buttonShown && _button is not null ? _button.GetPreferredSize(default).Width + this.Px(12) : 0);

    public override int HeightFor(int width) => Math.Max(this.Px(52),
        this.TextHeight(_name, TextSize.Body, true, TextWidth(width)) + this.TextHeight(_detail, TextSize.Supporting, false, TextWidth(width)) + this.Px(10));

    protected override void OnLayout(LayoutEventArgs e)
    {
        base.OnLayout(e);
        if (_button is null) return;
        var size = _button.GetPreferredSize(default);
        _button.SetBounds(Width - size.Width, (Height - size.Height) / 2, size.Width, size.Height);
    }

    protected override void OnPaint(PaintEventArgs e)
    {
        base.OnPaint(e);
        var g = e.Graphics;
        g.Clear(Colors.Card);
        float size = this.Px(34), top = (Height - size) / 2;
        var circle = new RectangleF(0, top, size, size);

        if (!_first) Connector(g, 0, top, _soundArrives);
        if (!_last) Connector(g, top + size, Height, _soundLeaves);

        var (back, ink) = _look switch
        {
            NodeLook.Flowing => (Colors.Signal, Colors.OnSignal),
            NodeLook.Muted => (Colors.Muted.Back, Colors.Muted.Text),
            NodeLook.Problem => (Colors.Attention.Back, Colors.Attention.Text),
            NodeLook.Ready => (Colors.Card, Colors.Text),
            _ => (Colors.Raised, Colors.Text),
        };
        using (var brush = new SolidBrush(back)) g.FillEllipse(brush, circle);
        if (_look == NodeLook.Ready || SystemInformation.HighContrast)
        {
            using var pen = new Pen(Colors.Text, this.Px(2));
            g.DrawEllipse(pen, RectangleF.Inflate(circle, -this.Px(1), -this.Px(1)));
        }
        float icon = this.Px(18);
        Shapes.Draw(g, _icon, new RectangleF((size - icon) / 2, top + (size - icon) / 2, icon, icon), ink);

        int x = this.Px(34 + 12), width = TextWidth(Width);
        int nameHeight = this.TextHeight(_name, TextSize.Body, true, width);
        int y = (Height - nameHeight - this.TextHeight(_detail, TextSize.Supporting, false, width)) / 2;
        TextRenderer.DrawText(g, _name, this.Font(TextSize.Body, true), new Rectangle(x, y, width, Height), Colors.Text, Scaling.Wrapped);
        DrawDetail(g, new Rectangle(x, y + nameHeight, width, Height));
    }

    /// <summary>One part of the detail may be bold. If the text needs several lines, all of it stays regular.</summary>
    private void DrawDetail(Graphics g, Rectangle area)
    {
        Font regular = this.Font(TextSize.Supporting), bold = this.Font(TextSize.Supporting, true);
        int at = _strong.Length > 0 ? _detail.IndexOf(_strong, StringComparison.Ordinal) : -1;
        if (at >= 0)
        {
            (string Text, Font Font)[] parts = [(_detail[..at], regular), (_strong, bold), (_detail[(at + _strong.Length)..], regular)];
            int[] widths = [.. parts.Select(p => TextRenderer.MeasureText(g, p.Text, p.Font, Size.Empty, Scaling.Line).Width)];
            if (widths.Sum() <= area.Width)
            {
                int x = area.X;
                for (int i = 0; i < parts.Length; x += widths[i++])
                    TextRenderer.DrawText(g, parts[i].Text, parts[i].Font, new Point(x, area.Y), Colors.Secondary, Scaling.Line);
                return;
            }
        }
        TextRenderer.DrawText(g, _detail, regular, area, Colors.Secondary, Scaling.Wrapped);
    }

    /// <summary>Half of the line to the next station. The other half belongs to the neighbour.</summary>
    private void Connector(Graphics g, float from, float to, bool flows)
    {
        float x = this.Px(17), dot = this.Px(2);
        using var brush = new SolidBrush(flows ? Colors.Signal : Colors.Outline);
        if (flows) g.FillRectangle(brush, x - dot / 2, from, dot, to - from);
        else for (float y = from; y < to; y += 2 * dot) g.FillRectangle(brush, x - dot / 2, y, dot, Math.Min(dot, to - y));
    }
}

/// <summary>Louder or softer, with a meter for what really goes to the sound output.</summary>
internal sealed class BoostCard : Card
{
    private readonly MicButton _reset = new("&Reset", ButtonLook.Link, c => c.Card, strong: true) { AccessibleName = "Reset volume boost" };
    private MeterBallistics _meter = new();
    private string _output = "";
    private bool _tooLoud;

    public BoostCard()
    {
        Slider.ValueChanged += (_, _) => Invalidate();
        _reset.Click += (_, _) => Slider.Value = 0;
        Controls.AddRange([Slider, _reset]);
    }

    public MicSlider Slider { get; } = new() { Minimum = -20, Maximum = 30, AccessibleName = "Volume boost in decibels" };

    public static string Decibels(int value) => value == 0 ? "0 dB" : $"{(value > 0 ? "+" : "\u2212")}{Math.Abs(value)} dB";

    public void Show(MainFacts facts)
    {
        _output = facts.Output;
        if (Slider.Value != facts.BoostDb) Slider.Value = facts.BoostDb;
        Invalidate();
    }

    public void ShowLevel(MeterBallistics meter)
    {
        _meter = meter;
        if (_tooLoud == meter.TooLoud) Invalidate(Bar);
        else Invalidate();
        _tooLoud = meter.TooLoud;
    }

    private Rectangle Bar => new(this.Px(16), this.Px(9 + 34 + 34 + 6), Width - 2 * this.Px(16), this.Px(8));

    public override int HeightFor(int width) => this.Px(9 + 34 + 34 + 6 + 8 + 5 + 9) + this.Font(TextSize.Supporting).Height + this.Px(1);

    protected override void OnLayout(LayoutEventArgs e)
    {
        base.OnLayout(e);
        int side = this.Px(16);
        var size = _reset.GetPreferredSize(default);
        _reset.SetBounds(Width - side - size.Width, this.Px(9), size.Width, this.Px(34));
        Slider.SetBounds(side, this.Px(9 + 34), Width - 2 * side, this.Px(34));
    }

    protected override void OnPaint(PaintEventArgs e)
    {
        base.OnPaint(e);
        var g = e.Graphics;
        int side = this.Px(16);
        var heading = new Rectangle(side, this.Px(9), _reset.Left - side - this.Px(4), this.Px(34));
        var strong = this.Font(TextSize.Body, true);
        TextRenderer.DrawText(g, "Volume boost", strong, heading, Colors.Text, Scaling.Line | TextFormatFlags.VerticalCenter);
        TextRenderer.DrawText(g, Decibels(Slider.Value), strong, heading, Colors.Text, Scaling.Line | TextFormatFlags.VerticalCenter | TextFormatFlags.Right);

        MeterDrawing.Bar(g, Bar, _meter, Color.FromArgb(56, Colors.Text), _meter.NearClipping ? Colors.Warning : Colors.Signal,
            Colors.Text, DeviceDpi / 96.0);
        var label = new Rectangle(side, Bar.Bottom + this.Px(5), Bar.Width, this.Font(TextSize.Supporting).Height);
        TextRenderer.DrawText(g, $"Sent to {_output}", this.Font(TextSize.Supporting), label, Colors.Secondary, Scaling.Line);
        TextRenderer.DrawText(g, _meter.TooLoud ? "Too loud. Lower the boost." : "Louder or softer, on this PC only",
            this.Font(TextSize.Supporting, _meter.TooLoud), label, _meter.TooLoud ? Colors.Text : Colors.Secondary, Scaling.Line | TextFormatFlags.Right);
    }
}

/// <summary>The buttons at the end, and the reason if the test is not possible now.</summary>
internal sealed class ActionRow : Block
{
    private const string Reason = "To test the path, stop on the phone first. The test never plays into a call.";

    public ActionRow() => Controls.AddRange([Test, Diagnostics, Forget]);

    public MicButton Test { get; } = new("&Test microphone path", ButtonLook.Soft, c => c.Background);
    public MicButton Diagnostics { get; } = new("&Diagnostics", ButtonLook.Soft, c => c.Background);
    public MicButton Forget { get; } = new("&Forget phone", ButtonLook.Destructive, c => c.Background);

    public void Show(MainFacts facts)
    {
        Test.Enabled = facts.State == ReceiverState.Waiting;
        Test.AccessibleDescription = Test.Enabled ? null : Reason;
        PerformLayout();
        Invalidate();
    }

    /// <summary>Puts the buttons next to each other, in several lines if the text is large.</summary>
    private int Arrange(int width, bool apply)
    {
        int x = 0, y = 0, gap = this.Px(8), line = 0;
        foreach (Control button in Controls)
        {
            var size = button.GetPreferredSize(default);
            if (x > 0 && x + size.Width > width) (x, y) = (0, y + line + gap);
            if (apply) button.SetBounds(x, y, size.Width, size.Height);
            x += size.Width + gap;
            line = size.Height;
        }
        return y + line;
    }

    public override int HeightFor(int width) =>
        Arrange(width, false) + (Test.Enabled ? 0 : this.Px(6) + this.TextHeight(Reason, TextSize.Supporting, false, width) + this.Px(2));

    protected override void OnLayout(LayoutEventArgs e)
    {
        base.OnLayout(e);
        Arrange(Width, true);
    }

    protected override void OnPaint(PaintEventArgs e)
    {
        e.Graphics.Clear(Colors.Background);
        if (Test.Enabled) return;
        var area = new Rectangle(0, Arrange(Width, false) + this.Px(6), Width, Height);
        TextRenderer.DrawText(e.Graphics, Reason, this.Font(TextSize.Supporting), area, Colors.Secondary, Scaling.Wrapped);
    }
}
