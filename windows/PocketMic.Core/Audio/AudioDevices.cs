using NAudio.CoreAudioApi;

namespace PocketMic.Core.Audio;

public sealed record AudioDevice(string Id, string Name)
{
    /// <summary>VB-CABLE names its playback side "CABLE Input". Voice apps then record from "CABLE Output".</summary>
    public bool IsVirtualCable => Name.StartsWith("CABLE", StringComparison.OrdinalIgnoreCase)
        && Name.Contains("Input", StringComparison.OrdinalIgnoreCase)
        && Name.Contains("VB-Audio", StringComparison.OrdinalIgnoreCase);
}

public static class AudioDevices
{
    public static IReadOnlyList<AudioDevice> Playback() => List(DataFlow.Render);
    public static IReadOnlyList<AudioDevice> Recording() => List(DataFlow.Capture);

    /// <summary>The one virtual cable, or null when there is none or the choice is not clear.</summary>
    public static AudioDevice? Suggest(IReadOnlyList<AudioDevice> playback) =>
        playback.Where(d => d.IsVirtualCable).ToList() is [var only] ? only : null;

    private static List<AudioDevice> List(DataFlow flow)
    {
        using var enumerator = new MMDeviceEnumerator();
        var result = new List<AudioDevice>();
        foreach (var device in enumerator.EnumerateAudioEndPoints(flow, DeviceState.Active))
            using (device) result.Add(new AudioDevice(device.ID, device.FriendlyName));
        return result;
    }
}
