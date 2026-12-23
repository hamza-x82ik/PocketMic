namespace PocketMic.Core.Security;

/// <summary>Where Duovaaz keeps its settings. Audio is never written here.</summary>
public static class AppPaths
{
    private const int Attempts = 20, PauseMs = 50;

    /// <summary>The folder keeps the project's first name. With a new one, every paired phone would be forgotten.</summary>
    public static string DefaultDataFolder =>
        Environment.GetEnvironmentVariable("POCKETMIC_DATA") is { Length: > 0 } custom
            ? custom
            : Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "PocketMic");

    /// <summary>
    /// Replaces a file completely or not at all, also after a crash or with an empty battery.
    /// Throws if that is not possible. The old file is then unchanged.
    /// </summary>
    public static void WriteAtomically(string path, byte[] content)
    {
        Directory.CreateDirectory(Path.GetDirectoryName(path)!);
        // A name of its own, so two writers never write into the same temporary file.
        string temp = $"{path}.{Guid.NewGuid():N}.tmp";
        try
        {
            using (var file = new FileStream(temp, FileMode.CreateNew, FileAccess.Write))
            {
                file.Write(content);
                file.Flush(flushToDisk: true); // the content must be on the disk before the old file is replaced
            }
            Retry(() => File.Move(temp, path, overwrite: true));
        }
        catch
        {
            try { File.Delete(temp); }
            catch (Exception e) when (e is IOException or UnauthorizedAccessException) { }
            throw;
        }
    }

    /// <summary>Returns null if the file does not exist.</summary>
    public static byte[]? Read(string path)
    {
        byte[]? content = null;
        Retry(() => content = File.Exists(path) ? File.ReadAllBytes(path) : null);
        return content;
    }

    /// <summary>Throws if the file is still there after about a second.</summary>
    public static void Delete(string path) => Retry(() => File.Delete(path));

    /// <summary>Removes what a crash left behind. Only call it while no other Duovaaz uses the folder.</summary>
    public static void DeleteLeftovers(string folder)
    {
        foreach (string file in Directory.GetFiles(folder, "*.tmp"))
        {
            // Only our own names: "settings.json.0123….tmp", and "settings.json.tmp" from older versions.
            string name = Path.GetFileName(file);
            string[] ours = ["settings.json.", "device.json.", "device.revoked.", "identity.bin."];
            if (!ours.Any(name.StartsWith)) continue;
            try { File.Delete(file); }
            catch (Exception e) when (e is IOException or UnauthorizedAccessException) { }
        }
    }

    private static void Retry(Action action)
    {
        for (int attempt = 1; ; attempt++)
        {
            try
            {
                action();
                return;
            }
            catch (Exception e) when (attempt < Attempts && (e is IOException or UnauthorizedAccessException))
            {
                Thread.Sleep(PauseMs);         // a virus scanner or backup may have the file open for a moment
            }
        }
    }
}

/// <summary>
/// Makes sure that only one receiver uses a data folder. Without it, the console program
/// could forget a phone while the open window still lets that phone in.
/// </summary>
public sealed class DataFolderLock : IDisposable
{
    private readonly FileStream _file;
    private DataFolderLock(FileStream file) => _file = file;

    /// <summary>Returns null if another Duovaaz is using the folder.</summary>
    public static DataFolderLock? TryAcquire(string folder)
    {
        Directory.CreateDirectory(folder);
        for (int attempt = 1; ; attempt++)
        {
            try
            {
                // Windows closes and deletes the file even if the program crashes.
                return new DataFolderLock(new FileStream(Path.Combine(folder, "in-use.lock"),
                    FileMode.OpenOrCreate, FileAccess.ReadWrite, FileShare.None, 1, FileOptions.DeleteOnClose));
            }
            catch (IOException) { return null; }
            catch (UnauthorizedAccessException) when (attempt < 5)
            {
                Thread.Sleep(50);              // the previous owner's file is just being deleted
            }
        }
    }

    public void Dispose() => _file.Dispose();
}
