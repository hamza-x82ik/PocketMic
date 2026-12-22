using PocketMic.Core.Server;
using QRCoder;

namespace PocketMic.App;

/// <summary>Shows the QR code and the manual code. Closing the window ends pairing mode.</summary>
internal sealed class PairingForm : Form
{
    private readonly ReceiverHost _host;
    private readonly PictureBox _qr = new() { SizeMode = PictureBoxSizeMode.Zoom, Size = new Size(300, 300), BackColor = Color.White, Anchor = AnchorStyles.None };
    private readonly Label _status = new() { AutoSize = true, MaximumSize = new Size(460, 0) };
    private readonly TextBox _manual = new() { Multiline = true, ReadOnly = true, Width = 460, Height = 190, Font = new Font(FontFamily.GenericMonospace, 9), TabStop = false };
    private readonly Button _again = new() { Text = "New code", AutoSize = true };
    private readonly System.Windows.Forms.Timer _timer = new() { Interval = 1000 };
    private DateTimeOffset _tokenExpires, _codeExpires;
    private string _code = "";

    public PairingForm(ReceiverHost host)
    {
        _host = host;
        Text = "Pair phone";
        FormBorderStyle = FormBorderStyle.FixedDialog;
        MaximizeBox = MinimizeBox = false;
        StartPosition = FormStartPosition.CenterParent;
        AutoScaleMode = AutoScaleMode.Dpi;
        AutoSize = true;
        AutoSizeMode = AutoSizeMode.GrowAndShrink;
        Padding = new Padding(16);

        var layout = new FlowLayoutPanel { FlowDirection = FlowDirection.TopDown, AutoSize = true, WrapContents = false };
        layout.Controls.Add(new Label { Text = "On the phone, open PocketMic and scan this code.", AutoSize = true, Font = new Font(Font, FontStyle.Bold) });
        layout.Controls.Add(_qr);
        layout.Controls.Add(_status);
        layout.Controls.Add(new Label { Text = "Or type the address on the phone:", AutoSize = true, Margin = new Padding(3, 12, 3, 3) });
        layout.Controls.Add(_manual);
        layout.Controls.Add(_again);
        Controls.Add(layout);

        _again.Click += (_, _) => NewCode();
        _timer.Tick += (_, _) => ShowTimeLeft();
        _host.Server.Paired += OnPaired;
        NewCode();
        _timer.Start();
    }

    private void NewCode()
    {
        var (offer, uri) = _host.OpenPairing();
        (_code, _tokenExpires, _codeExpires) = (offer.Code, offer.TokenExpires, offer.CodeExpires);
        using var data = QRCodeGenerator.GenerateQrCode(uri, QRCodeGenerator.ECCLevel.M);
        using var stream = new MemoryStream(new PngByteQRCode(data).GetGraphic(8));
        using var image = Image.FromStream(stream);
        _qr.Image?.Dispose();
        _qr.Image = new Bitmap(image);
        ShowTimeLeft();
    }

    private void ShowTimeLeft()
    {
        var now = DateTimeOffset.UtcNow;
        bool open = _host.Pairing.IsOpen;
        _qr.Visible = open;
        _status.Text = open ? $"The QR code works for {_tokenExpires - now:m\\:ss} more minutes."
            : "This code is no longer valid. Choose New code to try again.";
        string code = open && now < _codeExpires ? $"{_code}  ({_codeExpires - now:m\\:ss} left)" : "expired, choose New code";
        string addresses = string.Join(Environment.NewLine,
            TcpTransport.LocalAddresses().Select(a => $"  {a.Address}   ({a.Adapter})"));
        string text = $"Address:{Environment.NewLine}{addresses}{Environment.NewLine}Port:  {_host.WiFi.Port}{Environment.NewLine}"
            + $"Code:  {code}{Environment.NewLine}{Environment.NewLine}Fingerprint, must match on the phone:{Environment.NewLine}"
            + string.Join(Environment.NewLine, _host.Identity.FingerprintText.Chunk(40).Select(c => "  " + new string(c)));
        if (_manual.Text != text) _manual.Text = text;
    }

    private void OnPaired()
    {
        if (IsHandleCreated) BeginInvoke(() => { DialogResult = DialogResult.OK; Close(); });
    }

    protected override void OnFormClosed(FormClosedEventArgs e)
    {
        _host.Server.Paired -= OnPaired;
        _timer.Dispose();
        _host.Pairing.Close();
        _qr.Image?.Dispose();
        base.OnFormClosed(e);
    }
}
