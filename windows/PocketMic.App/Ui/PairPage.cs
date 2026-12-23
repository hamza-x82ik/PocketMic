using QRCoder;

namespace PocketMic.App.Ui;

/// <summary>Everything the pairing page shows.</summary>
/// <param name="QrLeft">Null when the QR code is no longer valid.</param>
/// <param name="CodeLeft">Null when the six digits are no longer valid.</param>
/// <param name="Fingerprint">Groups of four letters.</param>
internal sealed record PairFacts(string Uri, TimeSpan? QrLeft, string Code, TimeSpan? CodeLeft,
    IReadOnlyList<string> Addresses, int Port, IReadOnlyList<string> Fingerprint);

/// <summary>A QR code for the phone, and the same details to type by hand.</summary>
internal sealed class PairPage : Page
{
    private readonly PairHeader _header = new();
    private readonly QrPart _qr = new();
    private readonly Divider _line = new();
    private readonly MicButton _typing = new("", ButtonLook.Link, c => c.Background);
    private readonly ButtonRow _typingRow;
    private readonly Readings _details = new();
    private readonly Words _heading = new("Fingerprint, must match on the phone", TextSize.Body, true);
    private readonly PrintGrid _print = new();

    public PairPage()
    {
        _typingRow = new ButtonRow(false, _typing);
        Controls.AddRange([_header, _qr, _line, _typingRow, _details, _heading, _print]);
        _header.Cancel.Click += (_, _) => Cancelled?.Invoke();
        _qr.NewCode.Click += (_, _) => NewCode?.Invoke();
        _qr.NewCodeNow.Click += (_, _) => NewCode?.Invoke();
        _typing.Click += (_, _) => ShowTyping(!Typing);
        ShowTyping(false);
    }

    public event Action? Cancelled, NewCode;
    public MicButton Cancel => _header.Cancel;
    public bool Typing { get; private set; }

    public void ShowTyping(bool open)
    {
        Typing = open;
        _typing.Text = open ? "&Hide typed pairing" : "Pair by &typing instead";
        foreach (var part in new Control[] { _details, _heading, _print }) part.Visible = open;
        _typingRow.PerformLayout();
        Arrange();
    }

    public void Show(PairFacts facts)
    {
        _qr.Show(facts.Uri, facts.QrLeft);
        var rows = new List<Reading>();
        for (int i = 0; i < facts.Addresses.Count; i++) rows.Add(new(i == 0 ? "Address" : "", facts.Addresses[i], Fixed: true));
        if (rows.Count == 0) rows.Add(new("Address", "No network. Connect Windows to Wi-Fi first."));
        rows.Add(new("Port", $"{facts.Port}", Fixed: true));
        rows.Add(new("Six-digit code", facts.CodeLeft is null ? "Expired" : $"{facts.Code[..3]} {facts.Code[3..]}", Fixed: true, Large: true));
        rows.Add(new("", facts.CodeLeft is { } left ? $"Code expires in {left:m\\:ss}" : "Choose New code", Quiet: true));
        _details.Show(rows);
        _print.Show(facts.Fingerprint);
        Arrange();
    }

    protected override int SpaceBelow => this.Px(22);

    protected override IEnumerable<(Block Block, int Top, int Side)> Blocks()
    {
        int side = this.Px(22), gap = this.Px(14);
        yield return (_header, this.Px(20), side);
        yield return (_qr, gap, side);
        yield return (_line, gap, side);
        yield return (_typingRow, this.Px(10), side);
        if (!Typing) yield break;
        yield return (_details, this.Px(8), side);
        yield return (_heading, this.Px(12), side);
        yield return (_print, this.Px(6), side);
    }

    private sealed class PairHeader : Block
    {
        public PairHeader()
        {
            AccessibleRole = AccessibleRole.StaticText;
            AccessibleName = "Pair phone";
            Controls.Add(Cancel);
        }

        public MicButton Cancel { get; } = new("Cancel", ButtonLook.Soft, c => c.Background);

        public override int HeightFor(int width) => Math.Max(Cancel.GetPreferredSize(default).Height, this.Font(TextSize.Title, true).Height);

        protected override void OnLayout(LayoutEventArgs e)
        {
            base.OnLayout(e);
            var size = Cancel.GetPreferredSize(default);
            Cancel.SetBounds(Width - size.Width, (Height - size.Height) / 2, size.Width, size.Height);
        }

        protected override void OnPaint(PaintEventArgs e)
        {
            base.OnPaint(e);
            e.Graphics.Clear(Colors.Background);
            TextRenderer.DrawText(e.Graphics, "Pair phone", this.Font(TextSize.Title, true), ClientRectangle, Colors.Text,
                Scaling.Line | TextFormatFlags.VerticalCenter);
        }
    }

    private sealed class Divider : Block
    {
        public override int HeightFor(int width) => Math.Max(1, this.Px(1));
        protected override void OnPaintBackground(PaintEventArgs e) => e.Graphics.Clear(Colors.Raised);
    }

    /// <summary>The QR code on the left, and what to do with it on the right.</summary>
    private sealed class QrPart : Block
    {
        private readonly QrImage _image = new();
        private readonly Stack _expired = Note.Make("Code expired", "Choose New code to try again.", c => c.Card, c => c.Background);
        private readonly Words _todo = new("On the phone, open PocketMic and choose **Scan QR code**.");
        private readonly Words _time = Words.Quiet("");
        private readonly ButtonRow _buttons;
        private bool _valid = true;

        public QrPart()
        {
            _buttons = new ButtonRow(false, NewCode, NewCodeNow);
            _buttons.SetShown(NewCodeNow, false);
            (_expired.Visible, _expired.Middle) = (false, true);
            Controls.AddRange([_image, _expired, _todo, _time, _buttons]);
        }

        public MicButton NewCode { get; } = new("&New code", ButtonLook.Soft, c => c.Background);
        public MicButton NewCodeNow { get; } = new("&New code", ButtonLook.Main, c => c.Background);

        public void Show(string uri, TimeSpan? left)
        {
            if (_valid != left is not null)
            {
                _valid = left is not null;
                (_image.Visible, _expired.Visible) = (_valid, !_valid);
                bool focused = NewCode.Focused || NewCodeNow.Focused;
                _buttons.SetShown(NewCode, _valid);
                _buttons.SetShown(NewCodeNow, !_valid);
                _buttons.PerformLayout();
                if (focused) (_valid ? NewCode : NewCodeNow).Select();
            }
            _image.Show(uri);
            _time.Say(left is { } time ? $"QR code expires in {time:m\\:ss}" : "QR code expired");
        }

        private int ImageSize => this.Px(236);
        private int TextLeft => ImageSize + this.Px(18);

        private int TextHeight(int width) => _todo.HeightFor(width) + _time.HeightFor(width) + _buttons.HeightFor(width) + 2 * this.Px(10);

        public override int HeightFor(int width) => Math.Max(_valid ? ImageSize : this.Px(200), TextHeight(width - TextLeft));

        protected override void OnLayout(LayoutEventArgs e)
        {
            base.OnLayout(e);
            int width = Width - TextLeft, y = (Height - TextHeight(width)) / 2;
            _image.SetBounds(0, (Height - ImageSize) / 2, ImageSize, ImageSize);
            _expired.SetBounds(0, 0, ImageSize, Height);
            foreach (var part in new Block[] { _todo, _time, _buttons })
            {
                part.SetBounds(TextLeft, y, width, part.HeightFor(width));
                y = part.Bottom + this.Px(10);
            }
        }

        protected override void OnPaintBackground(PaintEventArgs e) => e.Graphics.Clear(Colors.Background);
    }

    /// <summary>Always black on white, also in the dark theme. Many phones cannot read it the other way round.</summary>
    private sealed class QrImage : Block
    {
        private string _uri = "";
        private bool[,] _dots = new bool[0, 0];

        public QrImage()
        {
            AccessibleRole = AccessibleRole.Graphic;
            AccessibleName = "QR code for pairing. You can also pair by typing.";
        }

        public void Show(string uri)
        {
            if (uri == _uri) return;
            _uri = uri;
            using var code = QRCodeGenerator.GenerateQrCode(uri, QRCodeGenerator.ECCLevel.M);
            int count = code.ModuleMatrix.Count;                 // with the white border that scanners need
            _dots = new bool[count, count];
            for (int y = 0; y < count; y++) for (int x = 0; x < count; x++) _dots[x, y] = code.ModuleMatrix[y][x];
            Invalidate();
        }

        public override int HeightFor(int width) => width;

        protected override void OnPaint(PaintEventArgs e)
        {
            base.OnPaint(e);
            var g = e.Graphics;
            g.Clear(Colors.Background);
            using (var paper = Shapes.Rounded(ClientRectangle, this.Px(8))) g.FillPath(Brushes.White, paper);
            int count = _dots.GetLength(0);
            // Every edge lies between two pixels, so the squares are sharp.
            int Edge(int i) => (int)Math.Round((double)i * Width / count);
            for (int y = 0; y < count; y++)
                for (int x = 0; x < count; x++)
                    if (_dots[x, y]) g.FillRectangle(Brushes.Black, Edge(x), Edge(y), Edge(x + 1) - Edge(x), Edge(y + 1) - Edge(y));
        }
    }

    /// <summary>The fingerprint in four columns, like on the phone.</summary>
    private sealed class PrintGrid : Block
    {
        private IReadOnlyList<string> _groups = [];

        public PrintGrid() => AccessibleRole = AccessibleRole.StaticText;

        public void Show(IReadOnlyList<string> groups)
        {
            if (groups.SequenceEqual(_groups)) return;
            _groups = groups;
            AccessibleName = "Fingerprint " + string.Join(", ", groups.Select(g => string.Join(' ', g.ToCharArray())));
            Invalidate();
        }

        private int Rows => (_groups.Count + 3) / 4;
        private Font Letters => Fonts.Fixed(TextSize.Body, false, DeviceDpi);
        private int RowHeight => Letters.Height + this.Px(9);

        public override int HeightFor(int width) => Rows * RowHeight - this.Px(6) + 2 * this.Px(14);

        protected override void OnPaint(PaintEventArgs e)
        {
            base.OnPaint(e);
            var g = e.Graphics;
            g.Clear(Colors.Background);
            using (var shape = Shapes.Rounded(ClientRectangle, this.Px(18)))
            using (var fill = new SolidBrush(Colors.Card)) g.FillPath(fill, shape);
            int side = this.Px(8), width = (Width - 2 * side) / 4;
            for (int i = 0; i < _groups.Count; i++)
                TextRenderer.DrawText(g, _groups[i], Letters, new Rectangle(side + i % 4 * width, this.Px(14) + i / 4 * RowHeight, width, Letters.Height),
                    Colors.Text, Scaling.Line | TextFormatFlags.HorizontalCenter);
        }
    }
}
