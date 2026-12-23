namespace PocketMic.Core.Audio;

/// <summary>
/// The sound device that plays the pipeline. The real one is <see cref="AudioOutput"/>.
/// Tests use a pretend one, so they need no sound card.
/// </summary>
public interface IAudioOutput : IDisposable
{
    /// <summary>Which Windows device to play into, or null if none was chosen yet.</summary>
    string? DeviceId { get; set; }

    /// <summary>Whether the device should be open. Only <see cref="SoundControl"/> sets this.</summary>
    bool Active { get; set; }

    bool IsPlaying { get; }
    double LatencyMs { get; }

    /// <summary>Null when sound can be played, otherwise a message for the user.</summary>
    string? Problem { get; }

    void Start();
}
