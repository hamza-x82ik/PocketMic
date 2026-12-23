using System.Net;
using System.Net.Security;
using System.Net.Sockets;
using System.Security.Cryptography;
using PocketMic.Core.Protocol;
using Xunit;

namespace PocketMic.Tests;

/// <summary>A minimal phone. It pins the certificate like the real app.</summary>
internal sealed class Phone(TcpClient tcp, SslStream tls) : IAsyncDisposable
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
