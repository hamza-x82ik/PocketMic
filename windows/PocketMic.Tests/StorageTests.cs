using PocketMic.Core.Security;
using PocketMic.Core.Server;
using Xunit;

namespace PocketMic.Tests;

/// <summary>These names are older than Duovaaz. If one changes, paired phones and settings are lost.</summary>
public class KeptNameTests
{
    [Fact]
    public void The_data_folder_keeps_its_name()
    {
        string? custom = Environment.GetEnvironmentVariable("POCKETMIC_DATA");
        Environment.SetEnvironmentVariable("POCKETMIC_DATA", null);
        try
        {
            string local = Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData);
            Assert.Equal(Path.Combine(local, "PocketMic"), AppPaths.DefaultDataFolder);
        }
        finally { Environment.SetEnvironmentVariable("POCKETMIC_DATA", custom); }
    }

    [Fact]
    public void The_pairing_code_keeps_its_beginning() =>
        Assert.StartsWith("pocketmic://pair?v=1&", PairingUri.Build(["192.0.2.10"], 8765, new byte[32], "token", "PC", null));
}

/// <summary>What is remembered when the disk refuses, another program holds a file, or Duovaaz restarts.</summary>
public sealed class StorageTests : IDisposable
{
    private readonly TempFolder _folder = new();
    private string DeviceFile => Path.Combine(_folder.Path, "device.json");
    private string RevokedFile => Path.Combine(_folder.Path, "device.revoked");
    private DeviceStore Open() => new(_folder.Path);
    private static FileStream Block(string path) => new(path, FileMode.Open, FileAccess.Read, FileShare.Read);
    public void Dispose() => _folder.Dispose();

    [Fact]
    public void Failed_pairing_keeps_the_earlier_phone()
    {
        var store = Open();
        string old = store.Pair("old", "Old phone")!;
        using (Block(DeviceFile)) Assert.ThrowsAny<Exception>(() => store.Pair("new", "New phone"));
        Assert.True(store.IsValid("old", old));
        Assert.True(Open().IsValid("old", old));
        Assert.Equal([DeviceFile], Directory.GetFiles(_folder.Path));      // no temporary file left behind
    }

    [Fact]
    public void Forget_reports_failure_while_a_restart_could_undo_it()
    {
        var store = Open();
        string credential = store.Pair("p", "Phone")!;
        Directory.CreateDirectory(RevokedFile);            // now the note cannot be written either
        using (Block(DeviceFile))
        {
            Assert.False(store.Forget());
            Assert.True(store.ForgetIncomplete);
            Assert.False(store.IsValid("p", credential));  // but nobody gets in now
        }
        Assert.True(Open().IsValid("p", credential));      // this is why it must not report success
        Assert.True(store.Forget());
        Assert.False(store.ForgetIncomplete);
        Assert.False(File.Exists(DeviceFile));
        Assert.False(Open().IsValid("p", credential));     // the disk works again, so a restart refuses the phone too
        Assert.Null(Open().Device);
    }

    [Fact]
    public void Restart_finishes_a_deletion_that_was_blocked()
    {
        var store = Open();
        string credential = store.Pair("p", "Phone")!;
        using (Block(DeviceFile)) Assert.True(store.Forget());
        Assert.True(File.Exists(DeviceFile));
        Assert.False(Open().IsValid("p", credential));
        Assert.Empty(Directory.GetFiles(_folder.Path));
    }

    [Fact]
    public void Phone_can_be_paired_again_after_a_blocked_deletion()
    {
        var store = Open();
        store.Pair("p", "Phone");
        using (Block(DeviceFile)) store.Forget();
        string credential = store.Pair("p", "Phone")!;
        Assert.True(Open().IsValid("p", credential));
        Assert.True(store.EraseRevoked());                 // repeating the old Forget must not touch the new phone
        Assert.True(Open().IsValid("p", credential));
    }

    [Fact]
    public void Pairing_from_before_a_forget_is_refused()
    {
        var store = Open();
        long before = store.Generation;
        store.Forget();
        Assert.Null(store.Pair("p", "Phone", before));
        Assert.Null(store.Device);
        Assert.False(File.Exists(DeviceFile));
    }

    [Fact]
    public async Task Forget_during_a_slow_write_wins()
    {
        var store = Open();
        store.Pair("p", "Phone");
        Task<string?> pairing;
        using (Block(DeviceFile))
        {
            pairing = Task.Run(() => store.Pair("p", "Phone"));
            await Task.Delay(150, TestContext.Current.CancellationToken);
            Assert.False(pairing.IsCompleted);             // the write waits for the blocked file
            store.Revoke();                                // returns at once
        }
        Assert.Null(await pairing);
        Assert.True(store.EraseRevoked());
        Assert.Null(store.Device);
        Assert.Null(Open().Device);
    }

    [Fact]
    public async Task Many_writers_leave_one_complete_file()
    {
        string path = Path.Combine(_folder.Path, "file.json");
        await Task.WhenAll(Enumerable.Range(1, 8).Select(n => Task.Run(() =>
            AppPaths.WriteAtomically(path, [.. Enumerable.Repeat((byte)n, 50_000)]))));
        byte[] content = File.ReadAllBytes(path);
        Assert.Equal(50_000, content.Length);
        Assert.Single(content.Distinct());
        Assert.Single(Directory.GetFiles(_folder.Path));
    }

    [Theory]
    [InlineData(""), InlineData("{"), InlineData("null"), InlineData("{\"Id\":\"p\"}")]
    public void Damaged_pairing_is_reported(string content)
    {
        File.WriteAllText(DeviceFile, content);
        var store = Open();
        Assert.Null(store.Device);
        Assert.NotNull(store.Problem);
        store.Pair("p", "Phone");
        Assert.Null(store.Problem);
    }

    [Fact]
    public void Folder_has_one_user_at_a_time()
    {
        using (var first = DataFolderLock.TryAcquire(_folder.Path))
        {
            Assert.NotNull(first);
            Assert.Null(DataFolderLock.TryAcquire(_folder.Path));      // so "duovaaz-cli forget" refuses
        }
        using var again = DataFolderLock.TryAcquire(_folder.Path);
        Assert.NotNull(again);
    }

    [Fact]
    public void Leftovers_of_a_crash_are_removed_but_nothing_else()
    {
        File.WriteAllText(Path.Combine(_folder.Path, "settings.json.0123.tmp"), "");
        File.WriteAllText(Path.Combine(_folder.Path, "device.revoked.0123.tmp"), "");
        File.WriteAllText(Path.Combine(_folder.Path, "notes.tmp"), "");
        AppPaths.DeleteLeftovers(_folder.Path);
        Assert.Equal(["notes.tmp"], Directory.GetFiles(_folder.Path).Select(Path.GetFileName));
    }

    [Fact]
    public void Settings_that_cannot_be_saved_are_not_used()
    {
        string path = Path.Combine(_folder.Path, "settings.json");
        var output = new FakeOutput();
        using (var host = new ReceiverHost(_folder.Path, 0, _ => output))
        {
            host.SaveSettings(host.Settings with { OutputDeviceId = "first", GainDb = 3 });
            using (Block(path))
                Assert.ThrowsAny<Exception>(() => host.SaveSettings(host.Settings with { OutputDeviceId = "second", GainDb = 9 }));
            Assert.Equal("first", host.Settings.OutputDeviceId);
            Assert.Equal("first", output.DeviceId);
            Assert.Equal(3, host.Pipeline.GainDb, 3);
        }
        using var restarted = new ReceiverHost(_folder.Path, 0, _ => output);
        Assert.Equal("first", restarted.Settings.OutputDeviceId);
    }
}
