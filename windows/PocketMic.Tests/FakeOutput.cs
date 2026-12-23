using PocketMic.Core.Audio;

namespace PocketMic.Tests;

/// <summary>Pretends to be a sound device. The tests read the pipeline themselves.</summary>
internal sealed class FakeOutput : IAudioOutput
{
    public string? DeviceId { get; set; } = "speaker";
    public bool Active { get; set; }
    public bool Broken { get; init; }
    public bool Disposed { get; private set; }
    public bool IsPlaying => Active && !Broken;
    public double LatencyMs => 0;
    public string? Problem => Broken ? "The device is broken." : null;
    public void Start() { }
    public void Dispose() => Disposed = true;
}
