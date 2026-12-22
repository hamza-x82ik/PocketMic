using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Security.Cryptography;

namespace PocketMic.Core.Server;

public sealed record LocalAddress(string Adapter, string Address);

/// <summary>
/// Accepts phones over the local network. It listens on every adapter, so it
/// keeps working when the laptop moves between a router and a phone hotspot,
/// but it only talks to private addresses.
/// </summary>
public sealed class TcpTransport(ReceiverServer server, byte[] fingerprint, int port, Action<string> log)
{
    public const int DefaultPort = 8765;
    private static readonly byte[] Question = "PMIC1?"u8.ToArray(), Answer = "PMIC1!"u8.ToArray();

    public int Port { get; private set; } = port;

    /// <summary>Null while listening, otherwise why Wi-Fi mode is not available.</summary>
    public string? Problem { get; private set; } = "Starting.";

    public Task RunAsync(CancellationToken ct) => Task.WhenAll(AcceptLoopAsync(ct), DiscoveryLoopAsync(ct));

    private async Task AcceptLoopAsync(CancellationToken ct)
    {
        while (!ct.IsCancellationRequested)
        {
            try
            {
                using var listener = new TcpListener(IPAddress.Any, Port);
                listener.Server.ExclusiveAddressUse = true;
                listener.Start(8);
                Port = ((IPEndPoint)listener.LocalEndpoint).Port;
                Problem = null;
                log($"Listening on TCP port {Port}.");
                while (true)
                {
                    var client = await listener.AcceptTcpClientAsync(ct).ConfigureAwait(false);
                    if (!IsPrivate(((IPEndPoint)client.Client.RemoteEndPoint!).Address))
                    {
                        client.Dispose();
                        continue;
                    }
                    client.NoDelay = true;
                    _ = HandleAsync(client, ct);
                }
            }
            catch (OperationCanceledException) { return; }
            catch (SocketException e)
            {
                // Happens when the port is taken, or after sleep. Try again shortly.
                Problem = e.SocketErrorCode == SocketError.AddressAlreadyInUse
                    ? $"TCP port {Port} is used by another program. Is PocketMic already running?"
                    : $"The network is not available ({e.SocketErrorCode}).";
                log(Problem);
                try { await Task.Delay(2000, ct).ConfigureAwait(false); }
                catch (OperationCanceledException) { return; }
            }
        }
    }

    private async Task HandleAsync(TcpClient client, CancellationToken ct)
    {
        using (client) await server.HandleAsync(client.GetStream(), TransportKind.WiFi, ct).ConfigureAwait(false);
    }

    /// <summary>Lets a paired phone find the laptop after its address changed (protocol/v1.md, section 8).</summary>
    private async Task DiscoveryLoopAsync(CancellationToken ct)
    {
        while (!ct.IsCancellationRequested)
        {
            try
            {
                // Wait until the TCP port is known.
                while (Problem is not null) await Task.Delay(200, ct).ConfigureAwait(false);
                using var udp = new UdpClient(new IPEndPoint(IPAddress.Any, Port));
                while (true)
                {
                    var packet = await udp.ReceiveAsync(ct).ConfigureAwait(false);
                    if (IsPrivate(packet.RemoteEndPoint.Address) && BuildAnswer(packet.Buffer, fingerprint, Port) is { } reply)
                        await udp.SendAsync(reply, packet.RemoteEndPoint, ct).ConfigureAwait(false);
                }
            }
            catch (OperationCanceledException) { return; }
            catch (SocketException)
            {
                try { await Task.Delay(2000, ct).ConfigureAwait(false); }
                catch (OperationCanceledException) { return; }
            }
        }
    }

    internal static byte[]? BuildAnswer(byte[] question, byte[] fingerprint, int port)
    {
        if (question.Length != 54 || !question.AsSpan(0, 6).SequenceEqual(Question)) return null;
        var nonce = question.AsSpan(6, 16);
        byte[] expected = SHA256.HashData([.. fingerprint, .. nonce]);
        if (!CryptographicOperations.FixedTimeEquals(expected, question.AsSpan(22))) return null;
        return [.. Answer, .. nonce, (byte)(port >> 8), (byte)port];
    }

    public static bool IsPrivate(IPAddress address)
    {
        if (address.IsIPv4MappedToIPv6) address = address.MapToIPv4();
        if (address.AddressFamily != AddressFamily.InterNetwork) return false;
        var b = address.GetAddressBytes();
        return b[0] is 10 or 127
            || (b[0] == 172 && b[1] is >= 16 and <= 31)
            || (b[0] == 192 && b[1] == 168)
            || (b[0] == 169 && b[1] == 254);
    }

    /// <summary>The addresses a phone could use, adapters with a gateway first.</summary>
    public static IReadOnlyList<LocalAddress> LocalAddresses() =>
        [.. NetworkInterface.GetAllNetworkInterfaces()
            .Where(n => n.OperationalStatus == OperationalStatus.Up
                     && n.NetworkInterfaceType != NetworkInterfaceType.Loopback)
            .Select(n => (Adapter: n, Properties: n.GetIPProperties()))
            .OrderByDescending(x => x.Properties.GatewayAddresses.Count > 0)
            .SelectMany(x => x.Properties.UnicastAddresses
                .Where(a => IsPrivate(a.Address) && !a.Address.ToString().StartsWith("169.254."))
                .Select(a => new LocalAddress(x.Adapter.Name, a.Address.ToString())))];
}
