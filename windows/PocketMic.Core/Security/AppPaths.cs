namespace PocketMic.Core.Security;

/// <summary>Where PocketMic keeps its settings. Audio is never written here.</summary>
public static class AppPaths
{
    public static string DefaultDataFolder =>
        Environment.GetEnvironmentVariable("POCKETMIC_DATA") is { Length: > 0 } custom
            ? custom
            : Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "PocketMic");

    /// <summary>Writes a file so that a crash or an empty battery cannot leave a damaged one behind.</summary>
    public static void WriteAtomically(string path, byte[] content)
    {
        Directory.CreateDirectory(Path.GetDirectoryName(path)!);
        string temp = path + ".tmp";
        using (var file = new FileStream(temp, FileMode.Create, FileAccess.Write))
        {
            file.Write(content);
            file.Flush(flushToDisk: true);     // the content must be on the disk before the old file is replaced
        }
        for (int attempt = 1; ; attempt++)
        {
            try
            {
                File.Move(temp, path, overwrite: true);
                return;
            }
            catch (Exception e) when (attempt < 20 && (e is IOException or UnauthorizedAccessException))
            {
                Thread.Sleep(50);              // a virus scanner or backup may have the old file open for a moment
            }
        }
    }
}
