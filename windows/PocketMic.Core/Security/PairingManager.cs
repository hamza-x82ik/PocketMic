using System.Buffers.Text;
using System.Security.Cryptography;
using System.Text;

namespace PocketMic.Core.Security;

public enum PairingResult { Accepted, Rejected, RateLimited }

public sealed record PairingOffer(string Token, string Code, DateTimeOffset TokenExpires, DateTimeOffset CodeExpires);

/// <summary>
/// Pairing is only possible after the user opened it on the laptop. Success,
/// too many wrong attempts or expiry closes it again.
/// </summary>
public sealed class PairingManager(TimeProvider time)
{
    public const int MaxAttempts = 5;
    private readonly Lock _lock = new();
    private PairingOffer? _offer;
    private int _failures;

    public PairingOffer Open()
    {
        var now = time.GetUtcNow();
        lock (_lock)
        {
            _failures = 0;
            return _offer = new PairingOffer(
                Base64Url.EncodeToString(RandomNumberGenerator.GetBytes(16)),
                RandomNumberGenerator.GetInt32(1_000_000).ToString("D6"),
                now.AddMinutes(5),
                now.AddMinutes(2));
        }
    }

    public void Close()
    {
        lock (_lock) _offer = null;
    }

    public bool IsOpen
    {
        get { lock (_lock) return _offer is { } o && time.GetUtcNow() < o.TokenExpires; }
    }

    /// <summary>Checks a token or code. An accepted one can never be used again.</summary>
    public PairingResult Redeem(string kind, string value)
    {
        lock (_lock)
        {
            if (_failures >= MaxAttempts) return PairingResult.RateLimited;
            if (_offer is not { } offer) return PairingResult.Rejected;

            var now = time.GetUtcNow();
            bool ok = kind switch
            {
                "token" => now < offer.TokenExpires && Same(value, offer.Token),
                "code" => now < offer.CodeExpires && Same(value, offer.Code),
                _ => false,
            };
            if (ok)
            {
                _offer = null;
                return PairingResult.Accepted;
            }
            if (++_failures < MaxAttempts) return PairingResult.Rejected;
            _offer = null;
            return PairingResult.RateLimited;
        }
    }

    private static bool Same(string a, string b) =>
        CryptographicOperations.FixedTimeEquals(Encoding.UTF8.GetBytes(a), Encoding.UTF8.GetBytes(b));
}
