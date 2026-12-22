using System.Buffers.Text;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;

namespace PocketMic.Core.Security;

public sealed record PairedDevice(string Id, string Name, string CredentialHash, DateTimeOffset PairedAt);

/// <summary>
/// Remembers the one phone that may connect. Only a hash of its credential is
/// stored, so this file cannot be used to log in.
/// </summary>
public sealed class DeviceStore
{
    private readonly Lock _lock = new();
    private readonly string _path;
    private PairedDevice? _device;

    public DeviceStore(string folder)
    {
        _path = Path.Combine(folder, "device.json");
        try
        {
            if (File.Exists(_path)) _device = JsonSerializer.Deserialize<PairedDevice>(File.ReadAllBytes(_path));
        }
        catch (JsonException)
        {
            _device = null;                    // damaged file: the phone has to pair again
        }
    }

    public PairedDevice? Device { get { lock (_lock) return _device; } }

    /// <summary>Stores the phone, replacing any earlier one, and returns its new secret credential.</summary>
    public string Pair(string id, string name)
    {
        string credential = Base64Url.EncodeToString(RandomNumberGenerator.GetBytes(32));
        lock (_lock)
        {
            _device = new PairedDevice(id, name, Hash(credential), DateTimeOffset.UtcNow);
            AppPaths.WriteAtomically(_path, JsonSerializer.SerializeToUtf8Bytes(_device));
        }
        return credential;
    }

    public bool IsValid(string id, string credential)
    {
        var device = Device;
        return device is not null
            && device.Id == id
            && CryptographicOperations.FixedTimeEquals(
                Encoding.ASCII.GetBytes(device.CredentialHash), Encoding.ASCII.GetBytes(Hash(credential)));
    }

    public void Forget()
    {
        lock (_lock)
        {
            _device = null;
            File.Delete(_path);
        }
    }

    private static string Hash(string credential) =>
        Convert.ToHexString(SHA256.HashData(Encoding.UTF8.GetBytes(credential)));
}
