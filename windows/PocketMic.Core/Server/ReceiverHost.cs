using System.Text.Json;
using PocketMic.Core.Audio;
using PocketMic.Core.Security;

namespace PocketMic.Core.Server;

public sealed record ReceiverSettings
{
    public string? OutputDeviceId { get; init; }

    /// <summary>Only to tell the user which device is missing.</summary>
    public string? OutputDeviceName { get; init; }
    public float GainDb { get; init; }
    public int Port { get; init; } = TcpTransport.DefaultPort;
    public bool WiFiEnabled { get; init; } = true;
    public bool BluetoothEnabled { get; init; } = true;
}

/// <summary>Another PocketMic already uses the same data folder.</summary>
public sealed class ReceiverBusyException() : IOException("PocketMic is already running. Look for its icon next to the clock, or close the console program.");

/// <summary>
/// The complete receiver without any user interface. The console program and
/// the desktop app both use this class.
/// </summary>
public sealed class ReceiverHost : IDisposable
{
    private readonly CancellationTokenSource _stop = new();
    private readonly string _settingsPath;
    private readonly Queue<string> _log = new();
    private readonly Lock _settingsLock = new();
    private readonly DataFolderLock _folder;
    private Task _transports = Task.CompletedTask;

    /// <param name="createOutput">Replaces the sound card in tests.</param>
    /// <exception cref="ReceiverBusyException">Another receiver uses the folder.</exception>
    public ReceiverHost(string? dataFolder = null, int? port = null, Func<PlaybackPipeline, IAudioOutput>? createOutput = null)
    {
        string folder = dataFolder ?? AppPaths.DefaultDataFolder;
        _folder = DataFolderLock.TryAcquire(folder) ?? throw new ReceiverBusyException();
        try
        {
            AppPaths.DeleteLeftovers(folder);
            _settingsPath = Path.Combine(folder, "settings.json");
            Settings = LoadSettings(_settingsPath);
            Identity = ReceiverIdentity.LoadOrCreate(folder);
            Devices = new DeviceStore(folder);
            if (Devices.Problem is { } problem) Log(problem);
            Pipeline = new PlaybackPipeline { GainDb = Settings.GainDb };
            Output = createOutput?.Invoke(Pipeline) ?? new AudioOutput(Pipeline, Log);
            Sound = new SoundControl(Pipeline, Output);
            Sound.SelectDevice(Settings.OutputDeviceId);
            Server = new ReceiverServer(Identity, Devices, Pairing, Sound, Log) { OutputProblem = () => Output.Problem };
            WiFi = new TcpTransport(Server, Identity.Fingerprint, port ?? Settings.Port, Log);
            Bluetooth = new BluetoothTransport(Server, Log);
        }
        catch
        {
            _folder.Dispose();
            throw;
        }
    }

    public ReceiverSettings Settings { get; private set; }
    public ReceiverIdentity Identity { get; }
    public DeviceStore Devices { get; }
    public PairingManager Pairing { get; } = new(TimeProvider.System);
    public PlaybackPipeline Pipeline { get; }
    public IAudioOutput Output { get; }
    public SoundControl Sound { get; }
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

    /// <summary>Stores the settings and then uses them. Throws and changes nothing if the disk refuses.</summary>
    public void SaveSettings(ReceiverSettings settings)
    {
        lock (_settingsLock)
        {
            AppPaths.WriteAtomically(_settingsPath, JsonSerializer.SerializeToUtf8Bytes(settings));
            Settings = settings;
            Sound.SelectDevice(settings.OutputDeviceId);
            Pipeline.GainDb = settings.GainDb;
        }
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

    private ReceiverSettings LoadSettings(string path)
    {
        if (AppPaths.Read(path) is not { } content) return new ReceiverSettings();
        try
        {
            if (JsonSerializer.Deserialize<ReceiverSettings>(content) is
                { Port: > 0 and < 65536, GainDb: >= -20 and <= 30 } settings) return settings;
        }
        catch (JsonException) { }
        Log("The settings file is damaged. PocketMic uses the default settings.");
        return new ReceiverSettings();
    }

    public void Dispose()
    {
        Sound.Close();
        _stop.Cancel();
        try { _transports.Wait(3000); }
        catch (AggregateException) { }
        Output.Dispose();
        _folder.Dispose();
    }
}
