using System.Buffers.Text;

namespace PocketMic.Core.Security;

/// <summary>Builds the text inside the pairing QR code (protocol/v1.md, section 7).</summary>
public static class PairingUri
{
    public static string Build(
        IEnumerable<string> hosts, int port, byte[] fingerprint, string token, string name, string? bluetoothAddress)
    {
        var parts = new List<string> { "v=1" };
        parts.AddRange(hosts.Select(h => "h=" + Uri.EscapeDataString(h)));
        parts.Add("p=" + port);
        parts.Add("f=" + Base64Url.EncodeToString(fingerprint));
        parts.Add("t=" + token);
        if (bluetoothAddress is not null) parts.Add("b=" + bluetoothAddress);
        parts.Add("n=" + Uri.EscapeDataString(name));
        return "pocketmic://pair?" + string.Join('&', parts);
    }
}
