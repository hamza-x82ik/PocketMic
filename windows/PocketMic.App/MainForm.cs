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
    private bool _loadingDevices, _savingSettings, _testing, _forgetting, _quitting, _hintShown;
    private string? _choiceProblem;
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
        _gain.ValueChanged += (_, _) => { Save(_host.Settings with { GainDb = _gain.Value }); ShowGain(); };
        _devices.SelectedIndexChanged += (_, _) => DeviceChosen();
        _devices.DropDown += (_, _) => LoadDevices();
        _pair.Click += (_, _) => { using var dialog = new PairingForm(_host); dialog.ShowDialog(this); };
        _test.Click += async (_, _) => await RunTestAsync();
        _forget.Click += async (_, _) => await ForgetPhoneAsync();
        _diagnosticsButton.Click += (_, _) => _diagnostics.Visible = !_diagnostics.Visible;
        _timer.Tick += (_, _) => UpdateView();

        ShowGain();
        LoadDevices();
        UpdateView();
        _host.Start();
        _timer.Start();
    }

    private void LoadDevices()
    {
        var list = AudioDevices.Playback();
        var choice = DeviceChoice.Resolve(list, _host.Settings.OutputDeviceId, _host.Settings.OutputDeviceName);
        // The only virtual cable is a safe automatic choice. Speakers never are, and
        // a device that the user chose earlier is never replaced.
        if (_host.Settings.OutputDeviceId is null && choice.Device is { } cable) SelectOutput(cable);
        _choiceProblem = choice.Problem;

        _loadingDevices = true;
        _devices.Items.Clear();
        foreach (var d in list) _devices.Items.Add(d);
        _devices.SelectedItem = list.FirstOrDefault(d => d.Id == _host.Settings.OutputDeviceId);
        _loadingDevices = false;
        ShowDeviceHint();
    }

    /// <summary>Notices a cable that was just installed or plugged in, without a restart of PocketMic.</summary>
    private void RefreshDevices()
    {
        if (_devices.DroppedDown || _testing) return;
        if (!AudioDevices.Playback().SequenceEqual(_devices.Items.Cast<AudioDevice>())) LoadDevices();
    }

    private void SelectOutput(AudioDevice device) =>
        Save(_host.Settings with { OutputDeviceId = device.Id, OutputDeviceName = device.Name });

    /// <summary>If the disk refuses, nothing changes, and the window shows the old values again.</summary>
    private void Save(ReceiverSettings settings)
    {
        if (_savingSettings) return;
        _savingSettings = true;
        try
        {
            _host.SaveSettings(settings);
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException)
        {
            _gain.Value = (int)Math.Clamp(_host.Settings.GainDb, _gain.Minimum, _gain.Maximum);
            MessageBox.Show(this, $"The setting could not be saved, so it was not changed.\n\n{e.Message}", "PocketMic",
                MessageBoxButtons.OK, MessageBoxIcon.Warning);
        }
        finally { _savingSettings = false; }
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
        SelectOutput(device);
        LoadDevices();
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
        _testing = true;
        _test.Enabled = _devices.Enabled = false;
        _test.Text = "Testing...";
        try
        {
            var result = await RoutingTest.RunAsync(_host.Sound, _host.Output, device);
            if (IsDisposed || _quitting) return;
            MessageBox.Show(this, $"{(result.Passed ? "Passed" : "Failed")}: {result.Message}\n\nRecorded from: {result.RecordedFrom}\nLevel: {result.LevelDb:F0} dB",
                "PocketMic", MessageBoxButtons.OK, result.Passed ? MessageBoxIcon.Information : MessageBoxIcon.Warning);
        }
        finally
        {
            _testing = false;
            if (!IsDisposed)
            {
                _test.Text = "Test microphone path";
                _devices.Enabled = true;
                UpdateView();
            }
        }
    }

    private async Task ForgetPhoneAsync()
    {
        string name = _host.Devices.Device?.Name ?? "the phone";
        if (MessageBox.Show(this, $"Forget {name}? It must be paired again before it can connect.", "PocketMic",
                MessageBoxButtons.YesNo) != DialogResult.Yes) return;
        _forgetting = true;
        _forget.Enabled = false;
        bool permanent = await Task.Run(_host.Server.ForgetDevice);        // the disk may need a second
        _forgetting = false;
        if (permanent || IsDisposed) return;
        MessageBox.Show(this, "The phone was disconnected and cannot connect now. But its pairing file could not be deleted, so it could connect again after a restart of PocketMic."
            + "\n\nPress Forget phone again in a moment.", "PocketMic", MessageBoxButtons.OK, MessageBoxIcon.Warning);
    }

    private void UpdateView()
    {
        if (Visible) _level.Show(_host.Pipeline.TakeLevel());
        if (_tick++ % 10 != 0) return;                     // the texts need only two updates per second

        var state = _host.Server.State;
        if (_tick % 40 == 1 && state == ReceiverState.Waiting) RefreshDevices();
        var device = _host.Devices.Device;
        string? outputProblem = _host.Output.Problem;
        if (state == ReceiverState.Waiting && outputProblem is not null) outputProblem = _choiceProblem ?? outputProblem;
        string? storageProblem = _host.Devices.ForgetIncomplete
            ? "The forgotten phone could connect again after a restart. Press Forget phone once more." : _host.Devices.Problem;
        var status = ReceiverStatus.Describe(state, _host.Server.CurrentSession, device?.Name, outputProblem, storageProblem);
        (_title.Text, _detail.Text) = (status.Title, status.Detail);
        _pair.Enabled = status.CanPair;
        _test.Enabled = status.CanTest && !_testing;
        var icon = status.Mood switch { StatusMood.Attention => _mutedIcon, StatusMood.Good => _liveIcon, _ => _waitingIcon };
        if (_tray.Icon != icon) _tray.Icon = Icon = icon;
        string tip = "PocketMic: " + _title.Text;
        if (_tray.Text != tip) _tray.Text = tip;
        _forget.Enabled = !_forgetting && (device is not null || _host.Devices.ForgetIncomplete);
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
            lines.Add($"Format:     {s.SampleRate} Hz over {ReceiverStatus.Transport(s)}, since {s.ConnectedAt:HH:mm:ss}");
            lines.Add($"Buffer:     {s.Buffer.DepthMs:F0} of {s.Buffer.TargetMs:F0} ms, device {_host.Output.LatencyMs:F0} ms");
            lines.Add($"Problems:   {s.MissingFrames} lost frames, {s.Buffer.Underflows} gaps, {s.Buffer.DroppedSamples * 1000 / s.SampleRate} ms skipped");
            lines.Add($"Round trip: {s.RoundTripMs:F1} ms, clock correction {_host.Pipeline.CorrectionPpm:F0} ppm");
        }
        lines.Add("");
        string text = string.Join(Environment.NewLine, lines) + Environment.NewLine + _host.RecentLog;
        if (_diagnostics.Text != text) _diagnostics.Text = text;
    }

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
