using System.Buffers.Binary;
using System.Net;
using System.Net.Security;
using System.Net.Sockets;
using System.Security.Cryptography;
using PocketMic.Core.Audio;
using PocketMic.Core.Protocol;
using PocketMic.Core.Security;
using PocketMic.Core.Server;
using Xunit;

namespace PocketMic.Tests;

/// <summary>Runs the real server on a loopback port with real TLS. Only the phone is a test client.</summary>
public sealed class ServerTests : IAsyncLifetime
{
    private readonly TempFolder _folder = new();
    private readonly CancellationTokenSource _stop = new();
    private readonly PairingManager _pairing = new(TimeProvider.System);
    private readonly PlaybackPipeline _pipeline = new();
    private readonly List<string> _log = [];
    private DeviceStore _devices = null!;
    private ReceiverIdentity _identity = null!;
    private ReceiverServer _server = null!;
    private TcpTransport _tcp = null!;
    private Task _running = Task.CompletedTask;

    public async ValueTask InitializeAsync()
    {
        _identity = ReceiverIdentity.LoadOrCreate(_folder.Path);
        _devices = new DeviceStore(_folder.Path);
        void Log(string line) { lock (_log) _log.Add(line); }
        _server = new ReceiverServer(_identity, _devices, _pairing, _pipeline, Log);
        _tcp = new TcpTransport(_server, _identity.Fingerprint, 0, Log);
        _running = _tcp.RunAsync(_stop.Token);
        await Until(() => _tcp.Problem is null);
    }

    public async ValueTask DisposeAsync()
    {
        await _stop.CancelAsync();
        await _running.WaitAsync(TimeSpan.FromSeconds(5));
        _folder.Dispose();
    }

    private static async Task Until(Func<bool> condition, int timeoutMs = 5000)
    {
        for (int i = 0; i < timeoutMs / 10; i++)
        {
            if (condition()) return;
            await Task.Delay(10);
        }
        Assert.Fail("Condition was not reached in time.");
    }

    private async Task<Phone> Connect(string id, string kind, string value, int rate = 48000, int version = 1, bool muted = false, int? port = null)
    {
        var phone = await Phone.OpenAsync(port ?? _tcp.Port, _identity.Fingerprint);
        await phone.Send(MessageType.Hello, new HelloMessage(version, id, "Test phone", new AuthInfo(kind, value),
            "pcm16", rate, 1, 10, muted), MessageJson.Default.HelloMessage);
        return phone;
    }

    private async Task<string> PairPhone(string id = "phone-1")
    {
        await using var phone = await Connect(id, "token", _pairing.Open().Token);
        string credential = (await phone.Expect(MessageType.Ready, MessageJson.Default.ReadyMessage)).Credential!;
        await phone.DisposeAsync();
        await Until(() => _server.State == ReceiverState.Waiting);
        return credential;
    }

    private static async Task AssertRejected(Phone phone, string code, bool retry = false)
    {
        var error = await phone.Expect(MessageType.Error, MessageJson.Default.ErrorMessage);
        Assert.Equal(code, error.Code);
        Assert.Equal(retry, error.Retry);
        await phone.DisposeAsync();
    }

    [Fact]
    public async Task Pair_then_reconnect_then_audio_reaches_the_output()
    {
        string credential = await PairPhone();
        await using var phone = await Connect("phone-1", "credential", credential);
        var ready = await phone.Expect(MessageType.Ready, MessageJson.Default.ReadyMessage);
        Assert.Null(ready.Credential);

        for (uint i = 0; i < 8; i++) await phone.SendAudio(i, 480, 16384);
        await Until(() => _server.CurrentSession?.Frames == 8);
        var output = new float[960];
        _pipeline.Read(output);
        Assert.Equal(0.5f, output[^1], 2);

        await phone.SendAudio(10, 480, 0);                 // 8 and 9 are missing
        await Until(() => _server.CurrentSession?.Frames == 9);
        Assert.Equal(2, _server.CurrentSession!.MissingFrames);
    }

    /// <summary>
    /// Bluetooth sockets have the same Windows class as these TCP sockets, so this
    /// tests everything in Bluetooth mode except the radio and the service lookup.
    /// </summary>
    [Fact]
    public async Task Bluetooth_path_pairs_streams_and_recovers_over_a_simulated_radio()
    {
        var bluetooth = new BluetoothTransport(_server, _ => { });
        using var listener = new Windows.Networking.Sockets.StreamSocketListener();
        listener.ConnectionReceived += (sender, e) => _ = bluetooth.HandleAsync(e.Socket, _stop.Token);
        await listener.BindEndpointAsync(new Windows.Networking.HostName("127.0.0.1"), "");
        int port = int.Parse(listener.Information.LocalPort);

        string credential;
        await using (var phone = await Connect("p", "token", _pairing.Open().Token, 16000, port: port))
        {
            credential = (await phone.Expect(MessageType.Ready, MessageJson.Default.ReadyMessage)).Credential!;
            Assert.Equal(TransportKind.Bluetooth, _server.CurrentSession!.Transport);
            Assert.Equal(60, _server.CurrentSession.Buffer.TargetMs, 1);
            for (uint i = 0; i < 300; i++) await phone.SendAudio(i, 160, 16384);
            await Until(() => _server.CurrentSession?.Frames == 300);
            Assert.Equal(0, _server.CurrentSession!.MissingFrames);
            Assert.True(_server.CurrentSession.Buffer.DepthMs <= 200);
        }
        // The phone went out of range without saying goodbye.
        await Until(() => _server.State == ReceiverState.Waiting);
        await using var again = await Connect("p", "credential", credential, 16000, port: port);
        await again.Expect(MessageType.Ready, MessageJson.Default.ReadyMessage);
        Assert.Equal(ReceiverState.Live, _server.State);
    }

    [Fact]
    public async Task Mute_silences_and_state_is_reported()
    {
        await using var phone = await Connect("p", "code", _pairing.Open().Code);
        await phone.Expect(MessageType.Ready, MessageJson.Default.ReadyMessage);
        for (uint i = 0; i < 8; i++) await phone.SendAudio(i, 480, 16384);
        await phone.Send(MessageType.Mute, new MuteMessage(true), MessageJson.Default.MuteMessage);
        await Until(() => _server.State == ReceiverState.Muted);
        Assert.Equal(0, _server.CurrentSession!.Buffer.DepthMs);
        await phone.Send(MessageType.Mute, new MuteMessage(false), MessageJson.Default.MuteMessage);
        await Until(() => _server.State == ReceiverState.Live);
        await phone.Send(MessageType.Stop, new StopMessage("user"), MessageJson.Default.StopMessage);
        await Until(() => _server.State == ReceiverState.Waiting);
        Assert.Equal("stopped on the phone", _server.LastDisconnectReason);
    }

    [Fact]
    public async Task Muted_hello_starts_muted()
    {
        await using var phone = await Connect("p", "code", _pairing.Open().Code, muted: true);
        await phone.Expect(MessageType.Ready, MessageJson.Default.ReadyMessage);
        Assert.Equal(ReceiverState.Muted, _server.State);
    }

    [Fact]
    public async Task Wrong_credentials_versions_and_formats_are_rejected()
    {
        await AssertRejected(await Connect("p", "credential", "nope"), "auth_failed");
        await AssertRejected(await Connect("p", "code", "000000"), "auth_failed");       // pairing is not open
        await AssertRejected(await Connect("p", "code", "000000", version: 2), "bad_version");
        await AssertRejected(await Connect("p", "code", "000000", rate: 22050), "bad_format");
        string token = _pairing.Open().Token;
        await using (var ok = await Connect("p", "token", token))
            await ok.Expect(MessageType.Ready, MessageJson.Default.ReadyMessage);
        await Until(() => _server.State == ReceiverState.Waiting);
        await AssertRejected(await Connect("q", "token", token), "auth_failed");         // used token
    }

    [Fact]
    public async Task Fifth_wrong_code_is_rate_limited()
    {
        _pairing.Open();
        for (int i = 0; i < 4; i++) await AssertRejected(await Connect("p", "code", "x"), "auth_failed");
        await AssertRejected(await Connect("p", "code", "x"), "rate_limited");
        Assert.False(_pairing.IsOpen);
    }

    [Fact]
    public async Task Second_phone_is_busy_but_same_phone_replaces_itself()
    {
        string credential = await PairPhone();
        await using var first = await Connect("phone-1", "credential", credential);
        await first.Expect(MessageType.Ready, MessageJson.Default.ReadyMessage);
        await AssertRejected(await Connect("phone-2", "token", _pairing.Open().Token), "busy");
        Assert.True(_pairing.IsOpen);                      // the token was not used up

        await using var again = await Connect("phone-1", "credential", credential);
        await again.Expect(MessageType.Ready, MessageJson.Default.ReadyMessage);
        await again.SendAudio(0, 480, 100);
        await Until(() => _server.CurrentSession?.Frames == 1);
        Assert.Equal(ReceiverState.Live, _server.State);
    }

    [Fact]
    public async Task Forget_disconnects_and_revokes()
    {
        string credential = await PairPhone();
        await using var phone = await Connect("phone-1", "credential", credential);
        await phone.Expect(MessageType.Ready, MessageJson.Default.ReadyMessage);
        _server.ForgetDevice();
        await phone.Expect(MessageType.Stop, MessageJson.Default.StopMessage);
        await Until(() => _server.State == ReceiverState.Waiting);
        await AssertRejected(await Connect("phone-1", "credential", credential), "auth_failed");
    }

    [Fact]
    public async Task Audio_before_hello_and_garbage_close_the_connection()
    {
        await using (var phone = await Phone.OpenAsync(_tcp.Port, _identity.Fingerprint))
        {
            await phone.SendAudio(0, 480, 0);
            Assert.Equal("protocol", (await phone.Expect(MessageType.Error, MessageJson.Default.ErrorMessage)).Code);
        }
        using var plain = new TcpClient();
        await plain.ConnectAsync(IPAddress.Loopback, _tcp.Port, TestContext.Current.CancellationToken);
        await plain.GetStream().WriteAsync("GET / HTTP/1.1\r\n\r\n"u8.ToArray(), TestContext.Current.CancellationToken);
        var rest = new byte[1024];
        try { while (await plain.GetStream().ReadAsync(rest, TestContext.Current.CancellationToken) > 0) { } }
        catch (IOException) { }
        await PairPhone();                                 // the server still works
    }

    [Fact]
    public async Task Silent_link_is_dropped_after_six_seconds()
    {
        await using var phone = await Connect("p", "code", _pairing.Open().Code);
        await phone.Expect(MessageType.Ready, MessageJson.Default.ReadyMessage);
        await Task.Delay(5000, TestContext.Current.CancellationToken);
        Assert.Equal(ReceiverState.Live, _server.State);
        await Until(() => _server.State == ReceiverState.Waiting, 3000);
        Assert.Contains("6 seconds", _server.LastDisconnectReason);
    }

    [Fact]
    public async Task Missing_sound_device_is_reported_without_using_up_the_code()
    {
        _server.OutputProblem = () => "No virtual cable.";
        string code = _pairing.Open().Code;
        await AssertRejected(await Connect("p", "code", code), "internal", retry: true);
        _server.OutputProblem = () => null;
        await using var phone = await Connect("p", "code", code);
        await phone.Expect(MessageType.Ready, MessageJson.Default.ReadyMessage);
    }

    [Fact]
    public async Task Secrets_never_reach_the_log()
    {
        var offer = _pairing.Open();
        await using var phone = await Connect("p", "token", offer.Token);
        string credential = (await phone.Expect(MessageType.Ready, MessageJson.Default.ReadyMessage)).Credential!;
        lock (_log)
            Assert.All(_log, l => { Assert.DoesNotContain(offer.Token, l); Assert.DoesNotContain(credential, l); Assert.DoesNotContain(offer.Code, l); });
    }

    /// <summary>A minimal phone. It pins the certificate like the real app.</summary>
    private sealed class Phone(TcpClient tcp, SslStream tls) : IAsyncDisposable
    {
        private readonly FrameReader _reader = new(tls);

        public static async Task<Phone> OpenAsync(int port, byte[] fingerprint)
        {
            var tcp = new TcpClient { NoDelay = true };
            await tcp.ConnectAsync(IPAddress.Loopback, port);
            var tls = new SslStream(tcp.GetStream(), false,
                (_, cert, _, _) => SHA256.HashData(cert!.GetRawCertData()).SequenceEqual(fingerprint));
            await tls.AuthenticateAsClientAsync("pocketmic");
            return new Phone(tcp, tls);
        }

        public Task Send<T>(MessageType type, T message, System.Text.Json.Serialization.Metadata.JsonTypeInfo<T> info) =>
            tls.WriteAsync(MessageJson.Encode(type, message, info)).AsTask();

        public Task SendAudio(uint sequence, int samples, short value)
        {
            var pcm = new short[samples];
            Array.Fill(pcm, value);
            return tls.WriteAsync(FrameWriter.Encode(MessageType.Audio,
                AudioHeader.Encode(sequence, sequence * (ulong)samples, pcm))).AsTask();
        }

        public async Task<T> Expect<T>(MessageType type, System.Text.Json.Serialization.Metadata.JsonTypeInfo<T> info) where T : class
        {
            using var timeout = new CancellationTokenSource(5000);
            while (await _reader.ReadAsync(timeout.Token) is { } frame)
            {
                if (frame.Type == MessageType.Ping && type != MessageType.Ping) continue;
                Assert.Equal(type, frame.Type);
                return MessageJson.Decode(frame, info);
            }
            throw new EndOfStreamException("The server closed the connection.");
        }

        public async ValueTask DisposeAsync()
        {
            await tls.DisposeAsync();
            tcp.Dispose();
        }
    }
}
