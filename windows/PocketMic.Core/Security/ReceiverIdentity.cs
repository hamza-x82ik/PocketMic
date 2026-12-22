using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;

namespace PocketMic.Core.Security;

/// <summary>
/// The receiver's own TLS certificate, created once per installation. Phones
/// recognise the laptop by its SHA-256 fingerprint. The private key is
/// encrypted with Windows DPAPI for the current user.
/// </summary>
public sealed class ReceiverIdentity
{
    private ReceiverIdentity(X509Certificate2 certificate)
    {
        Certificate = certificate;
        Fingerprint = SHA256.HashData(certificate.RawData);
    }

    public X509Certificate2 Certificate { get; }
    public byte[] Fingerprint { get; }

    /// <summary>Groups of four hex digits, easier to compare by eye.</summary>
    public string FingerprintText =>
        string.Join(' ', Convert.ToHexString(Fingerprint).Chunk(4).Select(c => new string(c)));

    public static ReceiverIdentity LoadOrCreate(string folder)
    {
        string path = Path.Combine(folder, "identity.bin");
        byte[] pfx;
        if (File.Exists(path))
        {
            // If this fails the error is shown. Silently making a new identity
            // would break the pairing without telling the user why.
            pfx = ProtectedData.Unprotect(File.ReadAllBytes(path), null, DataProtectionScope.CurrentUser);
        }
        else
        {
            pfx = Create();
            AppPaths.WriteAtomically(path, ProtectedData.Protect(pfx, null, DataProtectionScope.CurrentUser));
        }
        try
        {
            return new ReceiverIdentity(X509CertificateLoader.LoadPkcs12(pfx, null, X509KeyStorageFlags.UserKeySet));
        }
        finally
        {
            CryptographicOperations.ZeroMemory(pfx);
        }
    }

    private static byte[] Create()
    {
        using var key = ECDsa.Create(ECCurve.NamedCurves.nistP256);
        var request = new CertificateRequest("CN=PocketMic Receiver", key, HashAlgorithmName.SHA256);
        request.CertificateExtensions.Add(new X509BasicConstraintsExtension(false, false, 0, true));
        request.CertificateExtensions.Add(new X509KeyUsageExtension(X509KeyUsageFlags.DigitalSignature, true));
        request.CertificateExtensions.Add(
            new X509EnhancedKeyUsageExtension([new Oid("1.3.6.1.5.5.7.3.1")], false));   // TLS server
        var now = DateTimeOffset.UtcNow;
        using var certificate = request.CreateSelfSigned(now.AddDays(-2), now.AddYears(20));
        return certificate.Export(X509ContentType.Pkcs12);
    }
}
