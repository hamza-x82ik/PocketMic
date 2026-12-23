using System.Runtime.InteropServices;
using System.Text.RegularExpressions;
using NAudio.CoreAudioApi;

namespace PocketMic.Core.Audio;

/// <summary>
/// One playback or recording device. Windows builds the name from two parts, for example
/// "CABLE Input (VB-Audio Virtual Cable)". The user can rename the first part. The second
/// part is the <paramref name="Adapter"/>. Both sides of one cable have the same adapter.
/// </summary>
public sealed partial record AudioDevice(string Id, string Name, string Adapter)
{
    /// <summary>For VB-CABLE, voice apps record from the other side of the cable, "CABLE Output".</summary>
    public bool IsVirtualCable => CableAdapter().IsMatch(Adapter);

    /// <summary>Not renamed. Newer versions also have a 16-channel input, which is not the usual one.</summary>
    internal bool IsStandardInput => IsVirtualCable && Name.Contains("Input", StringComparison.OrdinalIgnoreCase);

    // "VB-Audio Virtual Cable", "VB-Audio Cable A". Windows adds "2- " after a reinstallation.
    [GeneratedRegex(@"^(\d+- )?VB-Audio .*Cable", RegexOptions.IgnoreCase)]
    private static partial Regex CableAdapter();
}

/// <summary>The device to use, or why there is none.</summary>
public sealed record DeviceChoice(AudioDevice? Device, string? Problem)
{
    /// <summary>
    /// The rules for the output device, the same in the window and in the console program.
    /// A device that the user chose earlier is never replaced by another one automatically.
    /// </summary>
    /// <param name="requested">Part of a name, or a number from the list.</param>
    public static DeviceChoice Resolve(
        IReadOnlyList<AudioDevice> playback, string? savedId, string? savedName = null, string? requested = null)
    {
        if (requested is not null)
        {
            var matches = int.TryParse(requested, out int n) && n >= 1 && n <= playback.Count
                ? [playback[n - 1]]
                : playback.Where(d => d.Name.Contains(requested, StringComparison.OrdinalIgnoreCase)).ToList();
            return matches switch
            {
                [var only] => new(only, null),
                [] => new(null, $"No playback device matches \"{requested}\"."),
                _ => new(null, $"\"{requested}\" matches several devices."),
            };
        }
        if (savedId is not null)
        {
            return playback.FirstOrDefault(d => d.Id == savedId) is { } saved
                ? new(saved, null)
                : new(null, $"The output device you chose before{(savedName is null ? "" : $", \"{savedName}\",")} is not available. Connect it again or choose another one.");
        }
        var cables = playback.Where(d => d.IsVirtualCable).ToList();
        if (cables.Count > 1 && cables.Where(d => d.IsStandardInput).ToList() is [var standard]) cables = [standard];
        return cables switch
        {
            [var only] => new(only, null),
            [] => new(null, "No virtual cable was found. Install VB-CABLE or choose an output device."),
            _ => new(null, "Several virtual cables were found. Choose the one to use."),
        };
    }

    /// <summary>The side of the cable that voice apps record from.</summary>
    public static DeviceChoice RecordingSide(AudioDevice cable, IReadOnlyList<AudioDevice> recording) =>
        recording.Where(d => d.Adapter == cable.Adapter).ToList() switch
        {
            [var only] => new(only, null),
            [] => new(null, "The recording side of this cable, \"CABLE Output\", is missing or disabled. Enable it under Windows sound settings, recording devices."),
            _ => new(null, "Several recording devices belong to this cable, so the test cannot tell which one to use."),
        };
}

public static class AudioDevices
{
    public static IReadOnlyList<AudioDevice> Playback() => List(DataFlow.Render);
    public static IReadOnlyList<AudioDevice> Recording() => List(DataFlow.Capture);

    private static List<AudioDevice> List(DataFlow flow)
    {
        var result = new List<AudioDevice>();
        try
        {
            using var enumerator = new MMDeviceEnumerator();
            foreach (var device in enumerator.EnumerateAudioEndPoints(flow, DeviceState.Active))
                using (device) result.Add(new AudioDevice(device.ID, device.FriendlyName, device.DeviceFriendlyName));
        }
        catch (COMException) { }                           // the audio service is off or a device just vanished
        return result;
    }
}
