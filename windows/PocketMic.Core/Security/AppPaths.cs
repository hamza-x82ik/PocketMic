namespace PocketMic.Core.Security;

/// <summary>Where PocketMic keeps its settings. Audio is never written here.</summary>
public static class AppPaths
{
    public static string DefaultDataFolder =>
        Environment.GetEnvironmentVariable("POCKETMIC_DATA") is { Length: > 0 } custom
            ? custom
            : Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "PocketMic");

    /// <summary>Writes a file so that a crash cannot leave a half-written one behind.</summary>
    public static void WriteAtomically(string path, byte[] content)
    {
        Directory.CreateDirectory(Path.GetDirectoryName(path)!);
        string temp = path + ".tmp";
        File.WriteAllBytes(temp, content);
        File.Move(temp, path, overwrite: true);
    }
}
