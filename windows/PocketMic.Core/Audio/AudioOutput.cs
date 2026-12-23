using System.Diagnostics;
using System.Runtime.InteropServices;
using NAudio.CoreAudioApi;
using NAudio.Wave;

namespace PocketMic.Core.Audio;

/// <summary>
/// Plays the pipeline into one chosen device. If that device disappears or
/// changes format it reports the problem and keeps trying the SAME device. It
/// never moves to the speakers by itself. The device is only open while
/// <see cref="Active"/> is set, so an idle receiver uses almost no power.
/// </summary>
public sealed class AudioOutput(PlaybackPipeline pipeline, Action<string> log) : IAudioOutput
{
    private readonly Lock _lock = new();
    private readonly AutoResetEvent _wake = new(false);
    private Thread? _thread;
    private volatile bool _disposed, _active, _restart;
    private volatile string? _deviceId;
    private volatile string? _playbackError;
    private long _lastRead;

    public string? DeviceId
    {
        get => _deviceId;
        set
        {
            if (_deviceId == value) return;
            _deviceId = value;
            _restart = true;
            _playbackError = null;
            _wake.Set();
        }
    }

    public bool Active
    {
        get => _active;
        set { _active = value; _wake.Set(); }
    }

    public bool IsPlaying { get; private set; }
    public double LatencyMs { get; private set; }

    /// <summary>Null when sound can be played, otherwise a message for the user.</summary>
    public string? Problem
    {
        get
        {
            if (_deviceId is not { } id) return "No output device is selected on the laptop.";
            if (_playbackError is { } error) return error;
            try
            {
                using var enumerator = new MMDeviceEnumerator();
                using var device = enumerator.GetDevice(id);
                return device.State == DeviceState.Active ? null : "The selected output device is disconnected or disabled.";
            }
            catch (Exception e) when (e is COMException or ArgumentException or InvalidCastException)
            {
                return "The selected output device no longer exists.";
            }
        }
    }

    public void Start()
    {
        lock (_lock)
        {
            if (_thread is not null) return;
            _thread = new Thread(Run) { IsBackground = true, Name = "PocketMic audio output" };
            _thread.Start();
        }
    }

    private void Run()
    {
        WasapiPlayer? player = null;
        void Close()
        {
            try { player?.Dispose(); }
            catch (COMException) { }           // the device is already gone
            player = null;
            IsPlaying = false;
        }

        while (!_disposed)
        {
            // After sleep some drivers stop asking for audio without reporting an error.
            bool stalled = player is not null
                && Stopwatch.GetElapsedTime(Volatile.Read(ref _lastRead)) > TimeSpan.FromSeconds(2);
            if (stalled) log("The sound device stopped responding. Opening it again.");
            if (stalled || _restart || !_active)
            {
                _restart = false;
                Close();
                // An old error must not block the next connection. Opening the device will tell.
                if (!_active) _playbackError = null;
            }
            if (_active && player is null && _deviceId is { } id)
            {
                try
                {
                    player = Open(id);
                    _playbackError = null;
                    IsPlaying = true;
                }
                catch (Exception e) when (e is COMException or ArgumentException or InvalidOperationException or InvalidCastException or NotSupportedException)
                {
                    Close();
                    SetError(Describe(e));
                }
            }
            _wake.WaitOne(player is null && !_active ? Timeout.Infinite : 1000);
        }
        Close();
    }

    private WasapiPlayer Open(string id)
    {
        using var enumerator = new MMDeviceEnumerator();
        var device = enumerator.GetDevice(id);
        if (device.State != DeviceState.Active)
            throw new InvalidOperationException("The selected output device is disconnected or disabled.");

        // Shared mode, so other programs can keep using the device.
        var player = new WasapiPlayerBuilder().WithDevice(device).WithSharedMode()
            .WithEventSync().WithLatency(20).WithLowLatency().WithMmcssThreadPriority("Pro Audio").Build();
        try
        {
            var mix = player.DeviceMixFormat;
            pipeline.SetOutputRate(mix.SampleRate);
            Volatile.Write(ref _lastRead, Stopwatch.GetTimestamp());
            player.PlaybackStopped += (_, e) =>
            {
                if (e.Exception is null) return;
                SetError(Describe(e.Exception));
                _restart = true;
                _wake.Set();
            };
            player.Init(new Provider(this, mix.SampleRate, mix.Channels));
            player.Play();
            LatencyMs = player.LatencyMilliseconds;
            log($"Playing to \"{player.DeviceFriendlyName}\" at {mix.SampleRate} Hz, {mix.Channels} channels, {LatencyMs:F0} ms device buffer.");
            return player;
        }
        catch
        {
            player.Dispose();
            throw;
        }
    }

    private void SetError(string message)
    {
        if (_playbackError != message) log(message);
        _playbackError = message;
    }

    private static string Describe(Exception e) => (uint)e.HResult switch
    {
        0x88890004 => "The output device was removed or its format changed. Trying again.",
        0x8889000A => "Another program is using the output device exclusively.",
        0x88890008 => "The output device does not accept this audio format.",
        0x88890010 => "The Windows audio service is not running.",
        0x80070490 => "The selected output device no longer exists.",
        _ => e is InvalidOperationException ? e.Message : $"The output device cannot be opened (0x{e.HResult:X8}).",
    };

    public void Dispose()
    {
        _disposed = true;
        _wake.Set();
        _thread?.Join(2000);
    }

    /// <summary>Copies the mono pipeline to every channel of the device.</summary>
    private sealed class Provider(AudioOutput owner, int rate, int channels) : IWaveProvider
    {
        private float[] _mono = new float[4096];

        public WaveFormat WaveFormat { get; } = WaveFormat.CreateIeeeFloatWaveFormat(rate, channels);

        public int Read(Span<byte> buffer)
        {
            Volatile.Write(ref owner._lastRead, Stopwatch.GetTimestamp());
            var output = MemoryMarshal.Cast<byte, float>(buffer);
            int frames = output.Length / channels;
            if (_mono.Length < frames) _mono = new float[frames];
            var mono = _mono.AsSpan(0, frames);
            owner.Pipeline.Read(mono);
            for (int i = 0; i < frames; i++) output.Slice(i * channels, channels).Fill(mono[i]);
            return buffer.Length;
        }
    }

    private PlaybackPipeline Pipeline => pipeline;
}
