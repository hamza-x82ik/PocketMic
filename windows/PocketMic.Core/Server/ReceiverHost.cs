using System.Text.Json;
using PocketMic.Core.Audio;
using PocketMic.Core.Security;

namespace PocketMic.Core.Server;

public sealed record ReceiverSettings
{
    public string? OutputDeviceId { get; init; }
    public float GainDb { get; init; }
    public int Port { get; init; } = TcpTransport.DefaultPort;
    public bool WiFiEnabled { get; init; } = true;
    public bool BluetoothEnabled { get; init; } = true;
}

/// <summary>
/// The complete receiver without any user interface. The console program and
/// the desktop app both use this class.
/// </summary>
public sealed class ReceiverHost : IDisposable
{
    private readonly CancellationTokenSource _stop = new();
    private readonly string _settingsPath;
    private readonly Queue<string> _log = new();
    private readonly Lock _outputLock = new();
    private Task _transports = Task.CompletedTask;

    public ReceiverHost(string? dataFolder = null, int? port = null)
    {
        string folder = dataFolder ?? AppPaths.DefaultDataFolder;
        Directory.CreateDirectory(folder);
        _settingsPath = Path.Combine(folder, "settings.json");
        Settings = LoadSettings(_settingsPath);
        Identity = ReceiverIdentity.LoadOrCreate(folder);
        Devices = new DeviceStore(folder);
        Pipeline = new PlaybackPipeline { GainDb = Settings.GainDb };
        Output = new AudioOutput(Pipeline, Log) { DeviceId = Settings.OutputDeviceId };
        Server = new ReceiverServer(Identity, Devices, Pairing, Pipeline, Log) { OutputProblem = () => Output.Problem };
        WiFi = new TcpTransport(Server, Identity.Fingerprint, port ?? Settings.Port, Log);
        Bluetooth = new BluetoothTransport(Server, Log);
        Server.StateChanged += () =>
        {
            // Two connections can report at the same moment. Without the lock an outdated
            // "waiting" could overwrite a newer "live", and the sound would stay off.
            lock (_outputLock) Output.Active = Server.State != ReceiverState.Waiting;
        };
    }

    public ReceiverSettings Settings { get; private set; }
    public ReceiverIdentity Identity { get; }
    public DeviceStore Devices { get; }
    public PairingManager Pairing { get; } = new(TimeProvider.System);
    public PlaybackPipeline Pipeline { get; }
    public AudioOutput Output { get; }
    public ReceiverServer Server { get; }
    public TcpTransport WiFi { get; }
    public BluetoothTransport Bluetooth { get; }

    /// <summary>Raised for every log line. Lines never contain audio, codes or credentials.</summary>
    public event Action<string>? LogLine;

    public void Start()
    {
        Output.Start();
        var running = new List<Task>();
        if (Settings.WiFiEnabled) running.Add(Task.Run(() => WiFi.RunAsync(_stop.Token)));
        if (Settings.BluetoothEnabled) running.Add(Task.Run(() => Bluetooth.RunAsync(_stop.Token)));
        _transports = Task.WhenAll(running);
    }

    public void SaveSettings(ReceiverSettings settings)
    {
        Settings = settings;
        Output.DeviceId = settings.OutputDeviceId;
        Pipeline.GainDb = settings.GainDb;
        AppPaths.WriteAtomically(_settingsPath, JsonSerializer.SerializeToUtf8Bytes(settings));
    }

    /// <summary>Opens pairing mode and returns what to show on the screen.</summary>
    public (PairingOffer Offer, string Uri) OpenPairing()
    {
        var offer = Pairing.Open();
        string uri = PairingUri.Build(TcpTransport.LocalAddresses().Select(a => a.Address), WiFi.Port,
            Identity.Fingerprint, offer.Token, Environment.MachineName, Settings.BluetoothEnabled ? Bluetooth.Address : null);
        return (offer, uri);
    }

    public string RecentLog { get { lock (_log) return string.Join(Environment.NewLine, _log); } }

    private void Log(string message)
    {
        string line = $"{DateTime.Now:HH:mm:ss}  {message}";
        lock (_log)
        {
            _log.Enqueue(line);
            if (_log.Count > 200) _log.Dequeue();
        }
        LogLine?.Invoke(line);
    }

    private static ReceiverSettings LoadSettings(string path)
    {
        try
        {
            if (File.Exists(path))
                return JsonSerializer.Deserialize<ReceiverSettings>(File.ReadAllBytes(path)) ?? new ReceiverSettings();
        }
        catch (JsonException) { }              // damaged settings file: use the defaults
        return new ReceiverSettings();
    }

    public void Dispose()
    {
        _stop.Cancel();
        try { _transports.Wait(3000); }
        catch (AggregateException) { }
        Output.Dispose();
    }
}
