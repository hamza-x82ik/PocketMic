using System.Buffers.Text;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;

namespace PocketMic.Core.Security;

public sealed record PairedDevice(string Id, string Name, string CredentialHash, DateTimeOffset PairedAt);

/// <summary>
/// Remembers the one phone that may connect. Only a hash of its credential is
/// stored, so this file cannot be used to log in.
///
/// A new phone counts only after it was written to the disk. Forgetting works the
/// other way round: it counts at once, and the disk follows. If the file cannot be
/// deleted, a second file names the revoked credential, so a restart refuses it too.
/// </summary>
public sealed class DeviceStore
{
    private readonly Lock _lock = new();               // protects the fields, only held for an instant
    private readonly Lock _files = new();              // one change on the disk at a time, may take a second
    private readonly string _path, _revokedPath;
    private PairedDevice? _device;
    private long _generation;
    private string? _notErased;                        // revoked, but a restart could still accept it
    private string? _storedHash;                       // what device.json contains. Protected by _files

    public DeviceStore(string folder)
    {
        _path = Path.Combine(folder, "device.json");
        _revokedPath = Path.Combine(folder, "device.revoked");
        if (AppPaths.Read(_path) is not { } content) return;
        var stored = Parse(content);
        _storedHash = stored?.CredentialHash;
        if (stored is null)
        {
            Problem = "The saved pairing is damaged. Pair the phone again.";
        }
        else if (AppPaths.Read(_revokedPath) is { } revoked && Encoding.ASCII.GetString(revoked) == stored.CredentialHash)
        {
            Erase(stored.CredentialHash);              // the phone was forgotten, only the file is left
        }
        else
        {
            _device = stored;
        }
    }

    /// <summary>Set if the saved pairing could not be used.</summary>
    public string? Problem { get; private set; }

    public PairedDevice? Device { get { lock (_lock) return _device; } }

    /// <summary>Changes with every pairing and every Forget. A check from an older generation is worthless.</summary>
    public long Generation { get { lock (_lock) return _generation; } }

    /// <summary>True if <see cref="Forget"/> has to be repeated, because a restart could undo it.</summary>
    public bool ForgetIncomplete { get { lock (_lock) return _notErased is not null; } }

    /// <summary>
    /// Stores the phone, replacing any earlier one, and returns its new secret credential.
    /// Returns null if the phone was forgotten in the meantime. Throws if the disk refuses.
    /// The earlier phone is still paired then.
    /// </summary>
    public string? Pair(string id, string name, long? expectedGeneration = null)
    {
        string credential = Base64Url.EncodeToString(RandomNumberGenerator.GetBytes(32));
        var device = new PairedDevice(id, name, Hash(credential), DateTimeOffset.UtcNow);
        lock (_files)
        {
            long generation = Generation;
            if (expectedGeneration is { } expected && expected != generation) return null;
            AppPaths.WriteAtomically(_path, JsonSerializer.SerializeToUtf8Bytes(device));
            _storedHash = device.CredentialHash;
            lock (_lock)
            {
                if (_generation == generation)
                {
                    _device = device;
                    _generation++;
                    _notErased = null;                 // the file with the old phone is gone
                    Problem = null;
                    return credential;
                }
            }
            // Forget was pressed while the file was being written.
            Erase(device.CredentialHash);
            return null;
        }
    }

    public bool IsValid(string id, string credential) => IsValid(id, credential, out _);

    /// <param name="generation">Compare it with <see cref="Generation"/> before relying on the answer later.</param>
    public bool IsValid(string id, string credential, out long generation)
    {
        PairedDevice? device;
        lock (_lock) (device, generation) = (_device, _generation);
        return device is not null
            && device.Id == id
            && CryptographicOperations.FixedTimeEquals(
                Encoding.ASCII.GetBytes(device.CredentialHash), Encoding.ASCII.GetBytes(Hash(credential)));
    }

    /// <summary>Step 1 of forgetting: from now on nobody gets in. Never waits and never fails.</summary>
    public void Revoke()
    {
        lock (_lock)
        {
            _notErased = _device?.CredentialHash ?? _notErased;
            _device = null;
            _generation++;
        }
    }

    /// <summary>Step 2: makes it permanent. Returns false if a restart could bring the phone back.</summary>
    public bool EraseRevoked()
    {
        lock (_files)
        {
            string? hash;
            lock (_lock) hash = _notErased;
            return hash is null || Erase(hash);
        }
    }

    public bool Forget()
    {
        Revoke();
        return EraseRevoked();
    }

    private bool Erase(string hash)
    {
        // If the file holds another phone or none, there is nothing to do. Then the note must
        // not be written either, because it may already name that other phone.
        bool permanent = _storedHash != hash;
        if (!permanent)
        {
            // First the note, then the deletion. One of the two is enough for a restart.
            permanent = Try(() => AppPaths.WriteAtomically(_revokedPath, Encoding.ASCII.GetBytes(hash)));
            if (Try(() => AppPaths.Delete(_path)))
            {
                permanent = true;
                _storedHash = null;
                Try(() => File.Delete(_revokedPath));
            }
        }
        lock (_lock)
        {
            if (permanent && _notErased == hash) _notErased = null;
            else if (!permanent) _notErased ??= hash;
        }
        return permanent;
    }

    private static bool Try(Action action)
    {
        try
        {
            action();
            return true;
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException) { return false; }
    }

    /// <summary>Returns null for anything that is not a complete record.</summary>
    private static PairedDevice? Parse(byte[] content)
    {
        try
        {
            return JsonSerializer.Deserialize<PairedDevice>(content) is
                { Id.Length: > 0, Name: not null, CredentialHash.Length: 64 } device ? device : null;
        }
        catch (JsonException) { return null; }
    }

    private static string Hash(string credential) =>
        Convert.ToHexString(SHA256.HashData(Encoding.UTF8.GetBytes(credential)));
}
