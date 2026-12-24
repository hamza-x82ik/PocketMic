using System.Diagnostics;
using System.Net.Security;
using System.Security.Authentication;
using PocketMic.Core.Audio;
using PocketMic.Core.Protocol;
using PocketMic.Core.Security;

namespace PocketMic.Core.Server;

public enum TransportKind { WiFi, Bluetooth }

public enum ReceiverState { Waiting, Live, Muted }

/// <summary>A snapshot of the current or most recent connection, for the UI and diagnostics.</summary>
public sealed record SessionInfo(
    string DeviceName, TransportKind Transport, int SampleRate, DateTimeOffset ConnectedAt,
    long Frames, long MissingFrames, double RoundTripMs, JitterStats Buffer);

/// <summary>
/// Speaks the Duovaaz protocol with one phone at a time. It does not know
/// whether the bytes travel over Wi-Fi or Bluetooth: each transport accepts a
/// connection and passes the stream to <see cref="HandleAsync"/>.
/// </summary>
public sealed class ReceiverServer(
    ReceiverIdentity identity, DeviceStore devices, PairingManager pairing, SoundControl sound,
    Action<string> log)
{
    public static readonly TimeSpan HandshakeTimeout = TimeSpan.FromSeconds(8);
    public static readonly TimeSpan LinkTimeout = TimeSpan.FromSeconds(6);

    // Strangers on the network may open connections, but only a few at once.
    private readonly SemaphoreSlim _handshakes = new(4);
    private readonly Lock _lock = new();
    private Session? _active;
    private volatile SessionInfo? _lastSession;

    /// <summary>Raised on a background thread whenever <see cref="State"/> may have changed.</summary>
    public event Action? StateChanged;

    /// <summary>Raised after a phone paired successfully.</summary>
    public event Action? Paired;

    /// <summary>Returns a message if sound cannot be played right now, otherwise null.</summary>
    public Func<string?> OutputProblem { get; set; } = () => null;

    public ReceiverState State
    {
        get
        {
            lock (_lock)
                return _active is null ? ReceiverState.Waiting
                    : _active.Muted ? ReceiverState.Muted : ReceiverState.Live;
        }
    }

    /// <summary>Lets a test hold a connection at a named place. Does nothing in the real programs.</summary>
    internal Action<string> TestPoint { get; set; } = _ => { };

    /// <summary>Tells a measurement the number of each frame that arrives. Null in the real programs.</summary>
    internal Action<uint>? FrameArrived { get; set; }

    public string? LastDisconnectReason { get; private set; }

    public SessionInfo? CurrentSession { get { lock (_lock) return _active?.Snapshot(); } }
    public SessionInfo? LastSession => CurrentSession ?? _lastSession;

    /// <summary>Ends the current connection. The phone is told not to come back by itself.</summary>
    public void Disconnect(string reason)
    {
        Session? session;
        lock (_lock) session = _active;
        session?.RequestStop(reason);
    }

    /// <summary>
    /// Revokes the paired phone. It is silent and locked out as soon as this method has
    /// started, whatever the disk does. Returns false if the change could not be stored,
    /// so that a restart might accept the phone again. Can take a second.
    /// </summary>
    public bool ForgetDevice()
    {
        pairing.Close();
        devices.Revoke();                      // also refuses a phone that is connecting right now
        Session? session;
        lock (_lock)
        {
            session = _active;
            _active = null;
            if (session is not null)
            {
                sound.EndSession(session.Buffer);
                _lastSession = session.Snapshot();
                LastDisconnectReason = "forgotten";
            }
        }
        session?.RequestStop("forgotten");
        StateChanged?.Invoke();
        bool permanent = devices.EraseRevoked();
        log(permanent ? "The phone was forgotten." : "The phone was disconnected, but the pairing file could not be deleted.");
        return permanent;
    }

    /// <summary>Runs one connection from TLS handshake to disconnect. Never throws.</summary>
    public async Task HandleAsync(Stream transport, TransportKind kind, CancellationToken ct)
    {
        if (!_handshakes.Wait(0, CancellationToken.None))
        {
            await transport.DisposeAsync().ConfigureAwait(false);
            return;
        }
        bool handshaking = true;
        Session? session = null;
        await using var tls = new SslStream(transport);
        string reason = "connection closed";
        try
        {
            TestPoint("accepted");
            using var timeout = CancellationTokenSource.CreateLinkedTokenSource(ct);
            timeout.CancelAfter(HandshakeTimeout);
            await tls.AuthenticateAsServerAsync(new SslServerAuthenticationOptions
            {
                ServerCertificate = identity.Certificate,
                EnabledSslProtocols = SslProtocols.Tls12 | SslProtocols.Tls13,
                ClientCertificateRequired = false,
            }, timeout.Token).ConfigureAwait(false);
            TestPoint("encrypted");

            var reader = new FrameReader(tls);
            (session, string? credential) = await GreetAsync(tls, reader, kind, timeout.Token).ConfigureAwait(false);
            if (session is null) return;
            // A newer connection may have replaced this one already. Then it must not get READY.
            using var ready = CancellationTokenSource.CreateLinkedTokenSource(timeout.Token, session.Closing);
            await session.SendAsync(MessageJson.Encode(MessageType.Ready,
                new ReadyMessage(1, Environment.MachineName, "pcm16", session.Format.SampleRate, 1,
                    AudioFormat.FrameMs, credential),
                MessageJson.Default.ReadyMessage), ready.Token).ConfigureAwait(false);
            TestPoint("ready");
            _handshakes.Release();
            handshaking = false;
            if (credential is not null)
            {
                log("A phone was paired.");
                Paired?.Invoke();
            }

            StateChanged?.Invoke();
            log($"Connected over {kind}: {session.Format.SampleRate} Hz.");
            TestPoint("listening");
            reason = await session.RunAsync(reader, FrameArrived, ct).ConfigureAwait(false);
        }
        catch (OperationCanceledException)
        {
            reason = session is null ? "handshake timed out" : ct.IsCancellationRequested ? "receiver stopped" : session.CloseReason;
        }
        catch (ProtocolException e)
        {
            reason = "protocol error: " + e.Message;
            await TrySendErrorAsync(tls, "protocol", e.Message, true).ConfigureAwait(false);
        }
        catch (Exception e) when (e is IOException or AuthenticationException or ObjectDisposedException
                                      or InvalidOperationException or System.Net.Sockets.SocketException)
        {
            reason = session is null ? "handshake failed" : session.CloseReason;
        }
        finally
        {
            if (handshaking) _handshakes.Release();
            if (session is not null)
            {
                TestPoint("closing");
                lock (_lock)
                {
                    // An old connection must not touch what belongs to its successor.
                    if (_active == session)
                    {
                        _active = null;
                        sound.EndSession(session.Buffer);
                        _lastSession = session.Snapshot();
                        LastDisconnectReason = reason;
                    }
                }
                session.Dispose();
                log($"Disconnected: {reason}.");
                StateChanged?.Invoke();
            }
        }
    }

    /// <summary>
    /// Checks HELLO and makes the phone the active one. Otherwise sends ERROR
    /// and returns null. The credential is only set for a newly paired phone.
    /// </summary>
    private async Task<(Session?, string? Credential)> GreetAsync(SslStream tls, FrameReader reader, TransportKind kind, CancellationToken ct)
    {
        // A phone that only wants to look at the certificate disconnects here.
        if (await reader.ReadAsync(ct).ConfigureAwait(false) is not { } first) return (null, null);
        if (first.Type != MessageType.Hello) throw new ProtocolException("Expected HELLO.");
        var hello = MessageJson.Decode(first, MessageJson.Default.HelloMessage);
        if (hello.Auth?.Value is null || hello.Auth.Kind is null || hello.DeviceId is not { Length: > 0 and <= 64 })
            throw new ProtocolException("HELLO is incomplete.");

        Task<(Session?, string?)> Forgotten() =>
            Reject("auth_failed", "The laptop has forgotten this phone. Pair it again.");

        Task<(Session?, string?)> Reject(string code, string message, bool retry = false) =>
            RejectAsync(tls, code, message, retry);

        if (hello.Version != 1)
            return await Reject("bad_version", "Please install the same version of Duovaaz on both devices.").ConfigureAwait(false);
        if (AudioFormat.FromHello(hello) is not { } format)
            return await Reject("bad_format", "The laptop does not support this audio format.").ConfigureAwait(false);

        bool isKnownDevice = false;
        long generation = devices.Generation;
        if (hello.Auth.Kind == "credential")
        {
            isKnownDevice = devices.IsValid(hello.DeviceId, hello.Auth.Value, out generation);
            if (!isKnownDevice)
                return await Reject("auth_failed", "The laptop does not know this phone. Pair it again.").ConfigureAwait(false);
        }

        TestPoint("validated");

        // Checked before a pairing code is used up.
        lock (_lock)
        {
            if (_active is not null && !(isKnownDevice && _active.DeviceId == hello.DeviceId)) goto busy;
        }
        if (OutputProblem() is { } problem)
            return await Reject("internal", problem, retry: true).ConfigureAwait(false);

        string? credential = null;
        string name = CleanName(hello.DeviceName);
        if (!isKnownDevice)
        {
            switch (pairing.Redeem(hello.Auth.Kind, hello.Auth.Value))
            {
                case PairingResult.Rejected:
                    return await Reject("auth_failed", "The pairing code is wrong or has expired.").ConfigureAwait(false);
                case PairingResult.RateLimited:
                    return await Reject("rate_limited", "Too many wrong codes. Open pairing on the laptop again.").ConfigureAwait(false);
            }
            try { credential = devices.Pair(hello.DeviceId, name, generation); }
            catch (Exception e) when (e is IOException or UnauthorizedAccessException)
            {
                return await Reject("internal", "The laptop could not save the pairing. Check its disk, then use a new code.").ConfigureAwait(false);
            }
            // The pairing started a new generation. From now on this phone relies on that one.
            if (credential is null || !devices.IsValid(hello.DeviceId, credential, out generation))
                return await Forgotten().ConfigureAwait(false);
        }

        var session = new Session(tls, hello.DeviceId, name, kind, format, hello.Muted, StateChangedFromSession);
        Session? replaced = null;
        bool admitted;
        lock (_lock)
        {
            // Owning the connection and owning the sound change together. Otherwise a slow
            // older greeting could put its own, dead stream in front of the newer one.
            if (admitted = devices.Generation == generation)
            {
                replaced = _active;
                _active = session;
                sound.BeginSession(session.Buffer);
            }
        }
        if (!admitted)
        {
            session.Dispose();
            return await Forgotten().ConfigureAwait(false);
        }
        TestPoint("admitted");
        replaced?.Abort("replaced by a newer connection from the same phone");

        return (session, credential);

    busy:
        return await Reject("busy", "Another phone is already connected.").ConfigureAwait(false);
    }

    private void StateChangedFromSession() => StateChanged?.Invoke();

    private async Task<(Session?, string?)> RejectAsync(SslStream tls, string code, string message, bool retry)
    {
        log($"Rejected a connection: {code}.");
        await TrySendErrorAsync(tls, code, message, retry).ConfigureAwait(false);
        return (null, null);
    }

    private static async Task TrySendErrorAsync(SslStream tls, string code, string message, bool retry)
    {
        try
        {
            using var timeout = new CancellationTokenSource(TimeSpan.FromSeconds(2));
            await tls.WriteAsync(MessageJson.Encode(MessageType.Error,
                new ErrorMessage(code, message, retry), MessageJson.Default.ErrorMessage), timeout.Token).ConfigureAwait(false);
            await tls.ShutdownAsync().WaitAsync(timeout.Token).ConfigureAwait(false);
            // Give the phone a moment to read the message before the socket closes.
            var rest = new byte[256];
            while (await tls.ReadAsync(rest, timeout.Token).ConfigureAwait(false) > 0) { }
        }
        catch (Exception e) when (e is IOException or OperationCanceledException or InvalidOperationException) { }
    }

    /// <summary>The name comes from the network, so it is shortened and stripped of control characters.</summary>
    private static string CleanName(string? name)
    {
        string clean = new((name ?? "").Where(c => !char.IsControl(c)).Take(40).ToArray());
        return clean.Trim() is { Length: > 0 } ok ? ok : "Phone";
    }

    /// <summary>One accepted phone connection.</summary>
    private sealed class Session(
        SslStream tls, string deviceId, string deviceName, TransportKind kind, AudioFormat format, bool muted,
        Action changed) : IDisposable
    {
        private readonly SemaphoreSlim _writeLock = new(1);
        private readonly CancellationTokenSource _closing = new();
        private readonly DateTimeOffset _connectedAt = DateTimeOffset.Now;
        private long _lastReceived = Stopwatch.GetTimestamp();
        private long _pingSentAt;
        private long _frames, _missing;
        private double _roundTripMs;

        public string DeviceId => deviceId;

        /// <summary>Cancelled when the connection has to end.</summary>
        public CancellationToken Closing => _closing.Token;
        public AudioFormat Format => format;
        public bool Muted { get; private set; } = muted;
        public string CloseReason { get; private set; } = "connection lost";
        public JitterBuffer Buffer { get; } = CreateBuffer(kind, format, muted);

        private static JitterBuffer CreateBuffer(TransportKind kind, AudioFormat format, bool muted)
        {
            var buffer = new JitterBuffer(format.SampleRate,
                kind == TransportKind.Bluetooth ? JitterOptions.Bluetooth : JitterOptions.WiFi);
            buffer.SetMuted(muted);
            return buffer;
        }

        public SessionInfo Snapshot() => new(
            deviceName, kind, format.SampleRate, _connectedAt,
            Interlocked.Read(ref _frames), Interlocked.Read(ref _missing), Volatile.Read(ref _roundTripMs), Buffer.Stats);

        public async Task<string> RunAsync(FrameReader reader, Action<uint>? arrived, CancellationToken ct)
        {
            using var linked = CancellationTokenSource.CreateLinkedTokenSource(ct, _closing.Token);
            var watchdog = WatchAsync(linked.Token);
            try
            {
                uint expected = 0;
                while (await reader.ReadAsync(linked.Token).ConfigureAwait(false) is { } frame)
                {
                    Volatile.Write(ref _lastReceived, Stopwatch.GetTimestamp());
                    switch (frame.Type)
                    {
                        case MessageType.Audio:
                            var header = AudioHeader.Parse(frame.Payload.Span, format.SamplesPerFrame, out var pcm);
                            // Unsigned subtraction also gives the right answer when the counter wraps.
                            uint gap = header.Sequence - expected;
                            if (gap < 0x8000_0000) Interlocked.Add(ref _missing, gap);
                            expected = header.Sequence + 1;
                            arrived?.Invoke(header.Sequence);
                            Interlocked.Increment(ref _frames);
                            if (!Muted) Buffer.Write(pcm);
                            break;
                        case MessageType.Mute:
                            Muted = MessageJson.Decode(frame, MessageJson.Default.MuteMessage).Muted;
                            Buffer.SetMuted(Muted);
                            changed();
                            break;
                        case MessageType.Ping:
                            var ping = MessageJson.Decode(frame, MessageJson.Default.PingMessage);
                            if (ping.Reply)
                                await SendPingAsync(ping.Id, false, linked.Token).ConfigureAwait(false);
                            else if (ping.Id == Volatile.Read(ref _pingSentAt))
                                Volatile.Write(ref _roundTripMs, Stopwatch.GetElapsedTime(ping.Id).TotalMilliseconds);
                            break;
                        case MessageType.Stop:
                            return "stopped on the phone";
                        case MessageType.Error:
                            return "the phone reported an error";
                        default:
                            throw new ProtocolException($"Unexpected {frame.Type} message.");
                    }
                }
                return CloseReason;
            }
            finally
            {
                await linked.CancelAsync().ConfigureAwait(false);
                await watchdog.ConfigureAwait(false);
            }
        }

        /// <summary>Measures the round trip and notices when the phone silently disappears.</summary>
        private async Task WatchAsync(CancellationToken ct)
        {
            try
            {
                for (int tick = 0; ; tick++)
                {
                    await Task.Delay(500, ct).ConfigureAwait(false);
                    if (Stopwatch.GetElapsedTime(Volatile.Read(ref _lastReceived)) > LinkTimeout)
                    {
                        Abort("nothing received for 6 seconds");
                        return;
                    }
                    if (tick % 4 != 0) continue;
                    // The id is the send time, so the answer alone gives the round trip.
                    long now = Stopwatch.GetTimestamp();
                    Volatile.Write(ref _pingSentAt, now);
                    await SendPingAsync(now, true, ct).ConfigureAwait(false);
                }
            }
            catch (Exception e) when (e is OperationCanceledException or IOException or ObjectDisposedException
                                          or InvalidOperationException) { }
        }

        private Task SendPingAsync(long id, bool reply, CancellationToken ct) =>
            SendAsync(MessageJson.Encode(MessageType.Ping, new PingMessage(id, reply), MessageJson.Default.PingMessage), ct);

        public async Task SendAsync(byte[] frame, CancellationToken ct)
        {
            await _writeLock.WaitAsync(ct).ConfigureAwait(false);
            try { await tls.WriteAsync(frame, ct).ConfigureAwait(false); }
            finally { _writeLock.Release(); }
        }

        public void RequestStop(string reason) => _ = Task.Run(async () =>
        {
            try
            {
                using var timeout = new CancellationTokenSource(TimeSpan.FromSeconds(1));
                await SendAsync(MessageJson.Encode(MessageType.Stop, new StopMessage(reason),
                    MessageJson.Default.StopMessage), timeout.Token).ConfigureAwait(false);
                await Task.Delay(200).ConfigureAwait(false);
            }
            catch (Exception e) when (e is IOException or OperationCanceledException or ObjectDisposedException
                                          or InvalidOperationException) { }
            Abort(reason);
        });

        public void Abort(string reason)
        {
            CloseReason = reason;
            Buffer.Clear();
            try { _closing.Cancel(); }
            catch (ObjectDisposedException) { }
        }

        public void Dispose() => _closing.Dispose();
    }
}
