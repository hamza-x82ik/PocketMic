using PocketMic.Core.Audio;
using PocketMic.Core.Server;

namespace PocketMic.App;

internal sealed class MainForm : Form
{
    private readonly ReceiverHost _host;
    private readonly Label _title = new() { AutoSize = true, Font = new Font("Segoe UI", 16, FontStyle.Bold) };
    private readonly Label _detail = new() { AutoSize = true, MaximumSize = new Size(430, 0) };
    private readonly LevelBar _level = new() { Height = 14, Width = 430, Margin = new Padding(3, 10, 3, 10) };
    private readonly ComboBox _devices = new() { DropDownStyle = ComboBoxStyle.DropDownList, Width = 430, DisplayMember = nameof(AudioDevice.Name) };
    private readonly Label _deviceHint = new() { AutoSize = true, MaximumSize = new Size(430, 0) };
    private readonly Label _gainLabel = new() { AutoSize = true, Margin = new Padding(3, 12, 3, 0) };
    private readonly TrackBar _gain = new() { Minimum = -20, Maximum = 30, TickFrequency = 10, Width = 430, AccessibleName = "Volume boost" };
    private readonly Button _pair = new() { Text = "Pair phone", AutoSize = true };
    private readonly Button _test = new() { Text = "Test microphone path", AutoSize = true };
    private readonly Button _forget = new() { Text = "Forget phone", AutoSize = true };
    private readonly Button _diagnosticsButton = new() { Text = "Diagnostics", AutoSize = true };
    private readonly TextBox _diagnostics = new() { Multiline = true, ReadOnly = true, Width = 430, Height = 200, ScrollBars = ScrollBars.Vertical, Visible = false, Font = new Font(FontFamily.GenericMonospace, 8.5f) };
    private readonly NotifyIcon _tray = new() { Text = "PocketMic", Visible = true };
    private readonly System.Windows.Forms.Timer _timer = new() { Interval = 50 };
    private readonly Icon _waitingIcon = MicIcon.Create(Color.SlateGray, false);
    private readonly Icon _liveIcon = MicIcon.Create(Color.SeaGreen, false);
    private readonly Icon _mutedIcon = MicIcon.Create(Color.Firebrick, true);
    private bool _loadingDevices, _quitting, _hintShown;
    private int _tick;

    public MainForm(ReceiverHost host)
    {
        _host = host;
        Text = "PocketMic";
        Icon = _waitingIcon;
        FormBorderStyle = FormBorderStyle.FixedSingle;
        MaximizeBox = false;
        AutoScaleMode = AutoScaleMode.Dpi;
        AutoSize = true;
        AutoSizeMode = AutoSizeMode.GrowAndShrink;
        Padding = new Padding(16);

        var buttons = new FlowLayoutPanel { AutoSize = true, Margin = new Padding(0, 12, 0, 0) };
        buttons.Controls.AddRange([_pair, _test, _forget, _diagnosticsButton]);
        var layout = new FlowLayoutPanel { FlowDirection = FlowDirection.TopDown, AutoSize = true, WrapContents = false };
        layout.Controls.AddRange([
            _title, _detail, _level,
            new Label { Text = "Send the phone's sound to:", AutoSize = true, Margin = new Padding(3, 6, 3, 3) },
            _devices, _deviceHint, _gainLabel, _gain, buttons, _diagnostics,
        ]);
        Controls.Add(layout);

        var menu = new ContextMenuStrip();
        menu.Items.Add("Open PocketMic", null, (_, _) => ShowWindow());
        menu.Items.Add("Disconnect phone", null, (_, _) => _host.Server.Disconnect("disconnected on the laptop"));
        menu.Items.Add(new ToolStripSeparator());
        menu.Items.Add("Quit", null, (_, _) => { _quitting = true; Close(); });
        _tray.ContextMenuStrip = menu;
        _tray.DoubleClick += (_, _) => ShowWindow();

        _gain.Value = (int)Math.Clamp(_host.Settings.GainDb, _gain.Minimum, _gain.Maximum);
        _gain.ValueChanged += (_, _) => { _host.SaveSettings(_host.Settings with { GainDb = _gain.Value }); ShowGain(); };
        _devices.SelectedIndexChanged += (_, _) => DeviceChosen();
        _devices.DropDown += (_, _) => LoadDevices();
        _pair.Click += (_, _) => { using var dialog = new PairingForm(_host); dialog.ShowDialog(this); };
        _test.Click += async (_, _) => await RunTestAsync();
        _forget.Click += (_, _) => ForgetPhone();
        _diagnosticsButton.Click += (_, _) => _diagnostics.Visible = !_diagnostics.Visible;
        _timer.Tick += (_, _) => UpdateView();

        ShowGain();
        LoadDevices();
        // The virtual cable is a safe automatic choice. Speakers never are.
        if (_host.Settings.OutputDeviceId is null && AudioDevices.Suggest(AudioDevices.Playback()) is { } cable)
        {
            _host.SaveSettings(_host.Settings with { OutputDeviceId = cable.Id });
            LoadDevices();
        }
        _host.Start();
        _timer.Start();
    }

    private void LoadDevices()
    {
        _loadingDevices = true;
        var list = AudioDevices.Playback();
        _devices.Items.Clear();
        foreach (var d in list) _devices.Items.Add(d);
        _devices.SelectedItem = list.FirstOrDefault(d => d.Id == _host.Settings.OutputDeviceId);
        _loadingDevices = false;
        ShowDeviceHint();
    }

    private void DeviceChosen()
    {
        if (_loadingDevices || _devices.SelectedItem is not AudioDevice device) return;
        if (!device.IsVirtualCable && MessageBox.Show(this,
                $"\"{device.Name}\" is not a virtual cable.\n\nYou would hear yourself through it, and voice apps could not use the phone as a microphone. Use it anyway?",
                "PocketMic", MessageBoxButtons.YesNo, MessageBoxIcon.Warning, MessageBoxDefaultButton.Button2) != DialogResult.Yes)
        {
            LoadDevices();
            return;
        }
        _host.SaveSettings(_host.Settings with { OutputDeviceId = device.Id });
        ShowDeviceHint();
    }

    private void ShowDeviceHint()
    {
        var selected = _devices.SelectedItem as AudioDevice;
        _deviceHint.Text = selected is { IsVirtualCable: true }
            ? "In Discord, Zoom and other apps, choose \"CABLE Output\" as the microphone."
            : _devices.Items.Cast<AudioDevice>().Any(d => d.IsVirtualCable)
                ? "Choose CABLE Input to use the phone as a microphone."
                : "VB-CABLE is not installed. Get it from vb-audio.com/Cable, install it and restart Windows.";
    }

    private void ShowGain() => _gainLabel.Text = $"Volume boost: {_gain.Value:+0;-0;0} dB";

    private async Task RunTestAsync()
    {
        if (_devices.SelectedItem is not AudioDevice device)
        {
            MessageBox.Show(this, "Choose an output device first.", "PocketMic");
            return;
        }
        _test.Enabled = false;
        _test.Text = "Testing...";
        try
        {
            var result = await RoutingTest.RunAsync(_host.Output, _host.Pipeline, device);
            if (IsDisposed) return;
            MessageBox.Show(this, $"{(result.Passed ? "Passed" : "Failed")}: {result.Message}\n\nRecorded from: {result.RecordedFrom}\nLevel: {result.LevelDb:F0} dB",
                "PocketMic", MessageBoxButtons.OK, result.Passed ? MessageBoxIcon.Information : MessageBoxIcon.Warning);
        }
        finally
        {
            _test.Enabled = true;
            _test.Text = "Test microphone path";
        }
    }

    private void ForgetPhone()
    {
        if (_host.Devices.Device is not { } device) return;
        if (MessageBox.Show(this, $"Forget {device.Name}? It must be paired again before it can connect.", "PocketMic",
                MessageBoxButtons.YesNo) == DialogResult.Yes) _host.Server.ForgetDevice();
    }

    private void UpdateView()
    {
        if (Visible) _level.Show(_host.Pipeline.TakeLevel());
        if (_tick++ % 10 != 0) return;                     // the texts need only two updates per second

        var state = _host.Server.State;
        var session = _host.Server.CurrentSession;
        string? problem = session is not null || _host.Devices.Device is not null ? _host.Output.Problem : null;
        var device = _host.Devices.Device;
        (_title.Text, _detail.Text) = (state, problem, device) switch
        {
            (_, { } p, _) => ("Sound problem", p),
            (ReceiverState.Live, _, _) => ("Live", $"{session?.DeviceName} is your microphone over {TransportName(session?.Transport)}."),
            (ReceiverState.Muted, _, _) => ("Muted", $"{session?.DeviceName} is connected but muted."),
            (_, _, null) => ("Not paired", "Choose Pair phone to connect your phone."),
            _ => ("Waiting", $"Press Start in PocketMic on {device.Name}."),
        };
        var icon = problem is not null || state == ReceiverState.Muted ? _mutedIcon : state == ReceiverState.Live ? _liveIcon : _waitingIcon;
        if (_tray.Icon != icon) _tray.Icon = Icon = icon;
        string tip = "PocketMic: " + _title.Text;
        if (_tray.Text != tip) _tray.Text = tip;
        _forget.Enabled = device is not null;
        if (Visible && _diagnostics.Visible) ShowDiagnostics();
    }

    private void ShowDiagnostics()
    {
        var lines = new List<string>
        {
            "Wi-Fi:      " + (_host.Settings.WiFiEnabled ? _host.WiFi.Problem ?? $"ready on port {_host.WiFi.Port}" : "off"),
            "Bluetooth:  " + (_host.Settings.BluetoothEnabled ? _host.Bluetooth.Problem ?? "ready" : "off"),
            "Last end:   " + (_host.Server.LastDisconnectReason ?? "none"),
        };
        foreach (var a in TcpTransport.LocalAddresses()) lines.Add($"Address:    {a.Address} ({a.Adapter})");
        if (_host.Server.LastSession is { } s)
        {
            lines.Add($"Format:     {s.SampleRate} Hz over {TransportName(s.Transport)}, since {s.ConnectedAt:HH:mm:ss}");
            lines.Add($"Buffer:     {s.Buffer.DepthMs:F0} of {s.Buffer.TargetMs:F0} ms, device {_host.Output.LatencyMs:F0} ms");
            lines.Add($"Problems:   {s.MissingFrames} lost frames, {s.Buffer.Underflows} gaps, {s.Buffer.DroppedSamples * 1000 / s.SampleRate} ms skipped");
            lines.Add($"Round trip: {s.RoundTripMs:F1} ms, clock correction {_host.Pipeline.CorrectionPpm:F0} ppm");
        }
        lines.Add("");
        string text = string.Join(Environment.NewLine, lines) + Environment.NewLine + _host.RecentLog;
        if (_diagnostics.Text != text) _diagnostics.Text = text;
    }

    private static string TransportName(TransportKind? kind) => kind == TransportKind.Bluetooth ? "Bluetooth" : "Wi-Fi";

    private void ShowWindow()
    {
        Show();
        WindowState = FormWindowState.Normal;
        Activate();
    }

    /// <summary>The X button hides the window, because the microphone should keep working. Quit is in the tray menu.</summary>
    protected override void OnFormClosing(FormClosingEventArgs e)
    {
        if (!_quitting && e.CloseReason == CloseReason.UserClosing)
        {
            e.Cancel = true;
            Hide();
            if (!_hintShown) _tray.ShowBalloonTip(4000, "PocketMic keeps running", "Right-click this icon to quit.", ToolTipIcon.Info);
            _hintShown = true;
            return;
        }
        _timer.Stop();
        _tray.Visible = false;
        base.OnFormClosing(e);
    }

    protected override void Dispose(bool disposing)
    {
        if (disposing)
        {
            _timer.Dispose();
            _tray.Dispose();
            _waitingIcon.Dispose();
            _liveIcon.Dispose();
            _mutedIcon.Dispose();
        }
        base.Dispose(disposing);
    }
}
