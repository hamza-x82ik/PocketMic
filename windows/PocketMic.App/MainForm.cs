using System.ComponentModel;
using System.Diagnostics;
using System.Runtime.InteropServices;
using PocketMic.App.Ui;
using PocketMic.Core.Audio;
using PocketMic.Core.Server;

namespace PocketMic.App;

/// <summary>Connects the window with the real receiver. How things look is decided in the folder Ui.</summary>
internal sealed class MainForm : MicWindow
{
    private const string CableWebsite = "https://vb-audio.com/Cable/";
    private const double SilenceSeconds = 3, LostSeconds = 60;       // the phone gives up after 60 seconds

    private readonly ReceiverHost _host;
    private readonly NotifyIcon _tray = new() { Text = "PocketMic" };
    private readonly TrayMenu _menu;
    private readonly System.Windows.Forms.Timer _timer = new() { Interval = 30 };
    private readonly Stopwatch _clock = Stopwatch.StartNew();
    private IReadOnlyList<AudioDevice> _devices = [];
    private CancellationTokenSource? _test;
    private Icon? _trayIcon;
    private string _trayState = "";
    private bool _savingSettings, _forgetting, _quitting, _hintShown;
    private string? _choiceProblem;
    private double _lastFrame, _nextTexts, _nextDevices, _silentFor;
    private ReceiverState _stateBefore;
    private double? _lostAt;

    public MainForm(ReceiverHost host)
    {
        _host = host;
        _menu = new TrayMenu(ShowWindow, () => _host.Server.Disconnect("disconnected on the laptop"), () => { _quitting = true; Close(); });
        _tray.ContextMenuStrip = _menu;
        _tray.DoubleClick += (_, _) => ShowWindow();

        View.Boost.Value = BoostFromSettings();
        View.Boost.ValueChanged += (_, _) => Save(_host.Settings with { GainDb = View.Boost.Value });
        View.InstallCable += OpenCableWebsite;
        View.ChooseOutput += ChooseOutput;
        View.PairPhone += OpenPairing;
        View.TestPath += AskForTest;
        View.ForgetPhone += AskToForget;
        View.DiagnosticsOpened += ShowDiagnostics;
        View.CopyDetails += CopyDetails;
        Pairing.Cancelled += ClosePairing;
        Pairing.NewCode += NewCode;
        _host.Server.Paired += OnPaired;
        _timer.Tick += (_, _) => Tick();

        LoadDevices();
        UpdateTexts();
        _tray.Visible = true;
        _host.Start();
        _timer.Start();
    }

    // ---------- What the window shows ----------

    private void Tick()
    {
        double now = _clock.Elapsed.TotalSeconds, passed = now - _lastFrame;
        _lastFrame = now;
        if (Visible)
        {
            var level = _host.Pipeline.TakeLevel();
            View.ShowLevel(level, _host.Settings.GainDb, passed);
            _silentFor = AudioLevel.ToDb(level.Peak) <= MeterBallistics.Nothing ? _silentFor + passed : 0;
        }
        else _silentFor = 0;                                 // nobody measured
        if (now < _nextTexts) return;                        // the texts need only two updates per second
        _nextTexts = now + 0.5;
        if (now >= _nextDevices && _host.Server.State == ReceiverState.Waiting && _test is null)
        {
            _nextDevices = now + 2;
            RefreshDevices();
        }
        UpdateTexts();
        if (Visible && View.DiagnosticsOpen) ShowDiagnostics();
        if (PairingOpen) ShowPairing();
    }

    private void UpdateTexts()
    {
        var state = _host.Server.State;
        WatchForLoss(state);
        if (state != ReceiverState.Live) _silentFor = 0;

        var facts = Facts(state);
        if (View.Show(facts)) ShowBehind();
        ShowState(facts.IconName);
        _menu.Show(facts);
        string tip = "PocketMic: " + facts.Title;
        if (tip.Length > 127) tip = tip[..127];              // Windows allows no more
        if (_tray.Text != tip) _tray.Text = tip;
        if (_trayState == facts.IconName) return;
        _trayState = facts.IconName;
        var before = _trayIcon;
        _tray.Icon = _trayIcon = Icons.Small(_trayState, Icons.TaskbarIsDark);
        before?.Dispose();
    }

    /// <summary>Asks the receiver for everything that the window has to know.</summary>
    private MainFacts Facts(ReceiverState state)
    {
        var settings = _host.Settings;
        var selected = SelectedDevice;
        string? problem = settings.OutputDeviceId is null ? null : _host.Output.Problem;
        // While nobody is connected, the text of the device list is more helpful: it knows the name.
        if (problem is not null && state == ReceiverState.Waiting) problem = _choiceProblem ?? problem;
        var session = _host.Server.LastSession;
        return new MainFacts(state, _host.Devices.Device?.Name ?? (state == ReceiverState.Waiting ? null : session?.DeviceName),
            session?.Transport == TransportKind.Bluetooth, settings.OutputDeviceId is null ? null : settings.OutputDeviceName ?? "Saved output", View.Boost.Value)
        {
            IsCable = selected?.IsVirtualCable ?? true,
            CableInstalled = _devices.Any(d => d.IsVirtualCable),
            OutputProblem = problem,
            OutputMissing = problem is not null && selected is null,
            PairingProblem = _host.Devices.ForgetIncomplete
                ? "The forgotten phone could connect again after a restart. Press Forget phone once more." : _host.Devices.Problem,
            ForgetIncomplete = _host.Devices.ForgetIncomplete && !_forgetting,
            Lost = _lostAt is not null,
            WasMuted = _lostAt is not null && _stateBefore == ReceiverState.Muted,
            Silent = state == ReceiverState.Live && _silentFor >= SilenceSeconds,
            Testing = _test is not null,
        };
    }

    /// <summary>
    /// Notices a connection that broke without anybody ending it. The phone then tries to come
    /// back for a minute. After that, or after a normal end, the window says "Waiting" again.
    /// </summary>
    private void WatchForLoss(ReceiverState state)
    {
        if (state != ReceiverState.Waiting)
        {
            (_stateBefore, _lostAt) = (state, null);
            return;
        }
        double now = _clock.Elapsed.TotalSeconds;
        // The reasons are texts from ReceiverServer. A code would be better, see BACKEND_REQUIREMENTS.md.
        if (_stateBefore != ReceiverState.Waiting && _lostAt is null
            && _host.Server.LastDisconnectReason is "nothing received for 6 seconds" or "connection lost") _lostAt = now;
        else if (_lostAt is null) _stateBefore = ReceiverState.Waiting;
        if (_lostAt + LostSeconds < now || _host.Devices.Device is null) (_stateBefore, _lostAt) = (ReceiverState.Waiting, null);
    }

    private void ShowDiagnostics() => View.ShowReadings(Diagnostics());

    private List<Reading> Diagnostics()
    {
        const string none = "\u2013";
        var s = _host.Server.CurrentSession;
        var rows = new List<Reading> { new("Wi-Fi", _host.Settings.WiFiEnabled ? _host.WiFi.Problem ?? $"Ready on port {_host.WiFi.Port}" : "Off") };
        rows.AddRange(TcpTransport.LocalAddresses().Select(a => new Reading("Address", $"{a.Address} ({a.Adapter})")));
        string? last = _host.Server.LastDisconnectReason;
        rows.AddRange([
            new("Bluetooth", _host.Settings.BluetoothEnabled ? _host.Bluetooth.Problem ?? "Ready" : "Off"),
            new("Last disconnect", last is null ? "None this session" : char.ToUpperInvariant(last[0]) + last[1..]),
            new("Transport", s is null ? none : ReceiverStatus.Transport(s)),
            new("Sample rate", s is null ? none : $"{s.SampleRate / 1000} kHz"),
            new("Buffer, now and target", s is null ? none : $"{s.Buffer.DepthMs:F0} of {s.Buffer.TargetMs:F0} ms"),
            new("Output device delay, estimate", s is null ? none : $"{_host.Output.LatencyMs:F0} ms"),
            new("Missing frames", s is null ? none : $"{s.MissingFrames}"),
            new("Gaps", s is null ? none : $"{s.Buffer.Underflows}"),
            new("Skipped audio", s is null ? none : $"{s.Buffer.DroppedSamples * 1000 / s.SampleRate} ms"),
            new("Round trip (not mic-to-call delay)", s is null ? none : $"{s.RoundTripMs:F0} ms"),
            new("Clock correction", s is null ? none : $"{_host.Pipeline.CorrectionPpm:F0} ppm"),
        ]);
        return rows;
    }

    /// <summary>For somebody who reports a problem. The log never contains codes or credentials.</summary>
    private void CopyDetails()
    {
        string text = string.Join(Environment.NewLine, Diagnostics().Select(r => $"{r.Name}: {r.Value}"))
            + Environment.NewLine + Environment.NewLine + _host.RecentLog;
        try { Clipboard.SetText(text); }
        catch (ExternalException) { Ask(Dialogs.Problem("Nothing was copied", "Another program is using the clipboard. Try again in a moment.", CloseDialog)); }
    }

    private void CloseDialog() => Ask(null);

    // ---------- Settings ----------

    private int BoostFromSettings() => (int)Math.Clamp(_host.Settings.GainDb, View.Boost.Minimum, View.Boost.Maximum);

    /// <summary>If the disk refuses, nothing changes, and the window shows the old values again.</summary>
    private bool Save(ReceiverSettings settings)
    {
        if (_savingSettings) return false;
        _savingSettings = true;
        try
        {
            _host.SaveSettings(settings);
            return true;
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException)
        {
            View.Boost.Value = BoostFromSettings();
            Ask(Dialogs.Problem("The setting wasn\u2019t saved", $"PocketMic could not write its settings file, so nothing was changed. {e.Message}", CloseDialog));
            return false;
        }
        finally { _savingSettings = false; }
    }

    // ---------- Sound output ----------

    private AudioDevice? SelectedDevice => _devices.FirstOrDefault(d => d.Id == _host.Settings.OutputDeviceId);

    private void LoadDevices()
    {
        _devices = AudioDevices.Playback();
        var choice = DeviceChoice.Resolve(_devices, _host.Settings.OutputDeviceId, _host.Settings.OutputDeviceName);
        // The only virtual cable is a safe automatic choice. Speakers never are, and
        // a device that the user chose earlier is never replaced.
        if (_host.Settings.OutputDeviceId is null && choice.Device is { } cable) SelectOutput(cable);
        _choiceProblem = choice.Problem;
    }

    /// <summary>Notices a cable that was just installed or plugged in, without a restart of PocketMic.</summary>
    private void RefreshDevices()
    {
        // An open list must not change under the mouse.
        if (OpenDialog is null && !AudioDevices.Playback().SequenceEqual(_devices)) LoadDevices();
    }

    private bool SelectOutput(AudioDevice device) =>
        Save(_host.Settings with { OutputDeviceId = device.Id, OutputDeviceName = device.Name });

    private void ChooseOutput()
    {
        if (_test is not null) return;
        LoadDevices();
        // Cables first, and the normal one before the others.
        var options = _devices.Select(d => new OutputOption(d.Id, d.Name, Hint(d), d.IsVirtualCable))
            .OrderBy(o => o.IsCable ? o.Hint == UseThisOne ? 0 : 1 : 2).ToList();
        string? missing = SelectedDevice is null && _host.Settings.OutputDeviceId is not null ? _host.Settings.OutputDeviceName ?? "Saved output" : null;
        Ask(Dialogs.Outputs(options, SelectedDevice?.Id, missing, option =>
        {
            CloseDialog();
            // A failed save opens its own dialog.
            if (_devices.FirstOrDefault(d => d.Id == option.Id) is not { } device || !SelectOutput(device)) return;
            LoadDevices();
            UpdateTexts();
        }, CloseDialog));
    }

    private const string UseThisOne = "Use this one for calls";

    private static string Hint(AudioDevice device) =>
        !device.IsVirtualCable ? "You would hear yourself. Call apps can\u2019t use it."
        : device.Name.Contains("16", StringComparison.Ordinal) ? "Similar name, 16 channels. Choose CABLE Input unless you know you need this."
        : UseThisOne;

    /// <summary>VB-CABLE has its own license and its own installer. PocketMic only opens the website of its maker.</summary>
    private void OpenCableWebsite()
    {
        try { Process.Start(new ProcessStartInfo(CableWebsite) { UseShellExecute = true })?.Dispose(); }
        catch (Win32Exception) { Ask(Dialogs.Problem("No browser opened", "Open vb-audio.com/Cable in your browser to get the virtual cable.", CloseDialog)); }
    }

    // ---------- Test ----------

    private void AskForTest()
    {
        if (SelectedDevice is not { } device) { ChooseOutput(); return; }
        Ask(Dialogs.TestQuestion(device.Name, device.IsVirtualCable, async () => await RunTestAsync(device), CloseDialog));
    }

    private async Task RunTestAsync(AudioDevice device)
    {
        if (_test is not null) return;
        using var test = new CancellationTokenSource();
        _test = test;
        Ask(Dialogs.TestRunning(device.IsVirtualCable, () => { test.Cancel(); CloseDialog(); }));
        RoutingResult result;
        try { result = await RoutingTest.RunAsync(_host.Sound, _host.Output, device, ct: test.Token); }
        finally { _test = null; }
        if (IsDisposed || _quitting) return;
        if (!test.IsCancellationRequested) Ask(ResultOf(device, result));
        UpdateTexts();
    }

    private Dialog ResultOf(AudioDevice device, RoutingResult result)
    {
        string output = MainFacts.Shorten(device.Name);
        if (result.Passed) return Dialogs.TestPassed(output, MainFacts.Shorten(result.RecordedFrom), result.LevelDb, device.IsVirtualCable, CloseDialog);
        bool silent = result.Message.StartsWith("Nothing was recorded", StringComparison.Ordinal);
        return Dialogs.TestFailed(silent ? "The tone didn\u2019t come back" : "The test didn\u2019t pass",
            silent && device.IsVirtualCable
                ? $"{MainFacts.Shorten(result.RecordedFrom)} stayed silent. Check it isn\u2019t disabled or muted in Windows sound settings. If you just installed the cable, restart Windows."
                : result.Message,
            async () => await RunTestAsync(device), ChooseOutput, CloseDialog);
    }

    // ---------- Pairing ----------

    private (string Uri, string Code, DateTimeOffset QrEnds, DateTimeOffset CodeEnds) _offer;

    private void OpenPairing()
    {
        NewCode();
        Pairing.ShowTyping(false);
        ShowPage(Pairing);
    }

    private void NewCode()
    {
        var (offer, uri) = _host.OpenPairing();
        _offer = (uri, offer.Code, offer.TokenExpires, offer.CodeExpires);
        ShowPairing();
    }

    private void ShowPairing()
    {
        var now = DateTimeOffset.UtcNow;
        bool open = _host.Pairing.IsOpen;
        TimeSpan? Left(DateTimeOffset end) => open && now < end ? end - now : null;
        Pairing.Show(new PairFacts(_offer.Uri, Left(_offer.QrEnds), _offer.Code, Left(_offer.CodeEnds),
            [.. TcpTransport.LocalAddresses().Select(a => $"{a.Address} ({a.Adapter})")], _host.WiFi.Port, _host.Identity.FingerprintText.Split(' ')));
    }

    /// <summary>Leaving the page ends pairing mode.</summary>
    private void ClosePairing()
    {
        _host.Pairing.Close();
        _offer = default;
        ShowPage(View);
        UpdateTexts();
    }

    private void OnPaired()
    {
        if (IsHandleCreated) BeginInvoke(() => { if (PairingOpen) ClosePairing(); });
    }

    // ---------- Forget ----------

    private void AskToForget()
    {
        if (_forgetting) return;
        string name = _host.Devices.Device?.Name ?? "the phone";
        Ask(Dialogs.Forget(name, _host.Server.State != ReceiverState.Waiting, async () => await ForgetPhoneAsync(name), CloseDialog));
    }

    private async Task ForgetPhoneAsync(string name)
    {
        if (_forgetting) return;
        CloseDialog();
        _forgetting = true;
        bool permanent;
        try { permanent = await Task.Run(_host.Server.ForgetDevice); }       // the disk may need a second
        finally { _forgetting = false; }
        if (IsDisposed || _quitting) return;
        UpdateTexts();
        if (!permanent) Ask(Dialogs.ForgetFailed(name == "the phone" ? "The phone" : name, async () => await ForgetPhoneAsync(name), CloseDialog));
    }

    // ---------- Window and tray ----------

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
            _test?.Cancel();
            if (OpenDialog is not null) CloseDialog();
            if (PairingOpen) ClosePairing();
            Hide();
            if (!_hintShown) _tray.ShowBalloonTip(4000, "PocketMic is still running",
                "Closing the window doesn\u2019t stop the mic. Stop it on your phone, or use this tray icon.", ToolTipIcon.Info);
            _hintShown = true;
            return;
        }
        _quitting = true;
        _timer.Stop();
        _host.Server.Paired -= OnPaired;
        _host.Pairing.Close();
        _tray.Visible = false;
        base.OnFormClosing(e);
    }

    protected override void Dispose(bool disposing)
    {
        if (disposing)
        {
            _timer.Dispose();
            _tray.Dispose();
            _menu.Dispose();
            _trayIcon?.Dispose();
        }
        base.Dispose(disposing);
    }
}
