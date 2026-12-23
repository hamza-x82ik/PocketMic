using System.Net;
using System.Security.Cryptography;
using PocketMic.Core.Security;
using PocketMic.Core.Server;
using Xunit;

namespace PocketMic.Tests;

public sealed class TempFolder : IDisposable
{
    public string Path { get; } = Directory.CreateTempSubdirectory("pocketmic-test-").FullName;
    public void Dispose() => Directory.Delete(Path, true);
}

public sealed class ManualTime : TimeProvider
{
    private DateTimeOffset _now = new(2026, 1, 1, 0, 0, 0, TimeSpan.Zero);
    public override DateTimeOffset GetUtcNow() => _now;
    public void Advance(TimeSpan by) => _now += by;
}

public class SecurityTests
{
    [Fact]
    public async Task Saved_files_are_replaced_completely_even_if_briefly_in_use()
    {
        using var folder = new TempFolder();
        string path = Path.Combine(folder.Path, "file.json");
        AppPaths.WriteAtomically(path, [1, 2, 3]);
        var reader = new FileStream(path, FileMode.Open, FileAccess.Read, FileShare.Read);
        var write = Task.Run(() => AppPaths.WriteAtomically(path, [4]));
        await Task.Delay(120);
        Assert.False(write.IsCompleted);                   // it waits instead of giving up
        await reader.DisposeAsync();
        await write.WaitAsync(TimeSpan.FromSeconds(5));
        Assert.Equal([4], File.ReadAllBytes(path));
        Assert.Single(Directory.GetFiles(folder.Path));    // no temporary file left behind
    }

    [Fact]
    public void Token_works_once()
    {
        var pairing = new PairingManager(new ManualTime());
        var offer = pairing.Open();
        Assert.Equal(22, offer.Token.Length);              // 16 bytes as base64url
        Assert.Equal(PairingResult.Accepted, pairing.Redeem("token", offer.Token));
        Assert.Equal(PairingResult.Rejected, pairing.Redeem("token", offer.Token));
        Assert.Equal(PairingResult.Rejected, pairing.Redeem("code", offer.Code));
        Assert.False(pairing.IsOpen);
    }

    [Fact]
    public void Code_expires_before_token()
    {
        var time = new ManualTime();
        var pairing = new PairingManager(time);
        var offer = pairing.Open();
        time.Advance(TimeSpan.FromMinutes(2.1));
        Assert.Equal(PairingResult.Rejected, pairing.Redeem("code", offer.Code));
        Assert.Equal(PairingResult.Accepted, pairing.Redeem("token", offer.Token));
        offer = pairing.Open();
        time.Advance(TimeSpan.FromMinutes(5.1));
        Assert.False(pairing.IsOpen);
        Assert.Equal(PairingResult.Rejected, pairing.Redeem("token", offer.Token));
    }

    [Fact]
    public void Fifth_wrong_attempt_closes_pairing()
    {
        var pairing = new PairingManager(new ManualTime());
        var offer = pairing.Open();
        for (int i = 0; i < 4; i++) Assert.Equal(PairingResult.Rejected, pairing.Redeem("code", "wrong"));
        Assert.Equal(PairingResult.RateLimited, pairing.Redeem("code", "wrong"));
        Assert.Equal(PairingResult.RateLimited, pairing.Redeem("code", offer.Code));
        Assert.Equal(PairingResult.Accepted, pairing.Redeem("code", pairing.Open().Code));
    }

    [Fact]
    public void Store_keeps_only_a_hash_and_forget_revokes()
    {
        using var folder = new TempFolder();
        string credential = new DeviceStore(folder.Path).Pair("id", "Phone")!;
        var reloaded = new DeviceStore(folder.Path);
        Assert.True(reloaded.IsValid("id", credential));
        Assert.False(reloaded.IsValid("other", credential));
        Assert.False(reloaded.IsValid("id", credential + "x"));
        Assert.DoesNotContain(credential, File.ReadAllText(Path.Combine(folder.Path, "device.json")));
        reloaded.Forget();
        Assert.False(new DeviceStore(folder.Path).IsValid("id", credential));
    }

    [Fact]
    public void Identity_survives_a_restart_and_key_is_encrypted()
    {
        using var folder = new TempFolder();
        var first = ReceiverIdentity.LoadOrCreate(folder.Path);
        var second = ReceiverIdentity.LoadOrCreate(folder.Path);
        Assert.Equal(first.Fingerprint, second.Fingerprint);
        Assert.True(second.Certificate.HasPrivateKey);
        Assert.ThrowsAny<CryptographicException>(() =>
            System.Security.Cryptography.X509Certificates.X509CertificateLoader.LoadPkcs12(
                File.ReadAllBytes(Path.Combine(folder.Path, "identity.bin")), null));
    }

    [Theory]
    [InlineData("192.168.1.5", true), InlineData("10.1.2.3", true), InlineData("172.16.0.1", true)]
    [InlineData("172.32.0.1", false), InlineData("8.8.8.8", false), InlineData("192.169.0.1", false)]
    public void Only_private_addresses_are_accepted(string address, bool expected) =>
        Assert.Equal(expected, TcpTransport.IsPrivate(IPAddress.Parse(address)));

    [Fact]
    public void Discovery_only_answers_phones_that_know_the_fingerprint()
    {
        byte[] fingerprint = RandomNumberGenerator.GetBytes(32), nonce = RandomNumberGenerator.GetBytes(16);
        byte[] question = [.. "PMIC1?"u8, .. nonce, .. SHA256.HashData([.. fingerprint, .. nonce])];
        Assert.Equal([.. "PMIC1!"u8, .. nonce, 0x22, 0x3D], TcpTransport.BuildAnswer(question, fingerprint, 8765)!);
        Assert.Null(TcpTransport.BuildAnswer(question, new byte[32], 8765));
        Assert.Null(TcpTransport.BuildAnswer(question[..20], fingerprint, 8765));
    }
}
