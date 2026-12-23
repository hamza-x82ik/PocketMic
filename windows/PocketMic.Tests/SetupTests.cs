using PocketMic.Core.Audio;
using PocketMic.Core.Protocol;
using PocketMic.Core.Server;
using Xunit;

namespace PocketMic.Tests;

/// <summary>Which device is used, and what the window tells the user first.</summary>
public class SetupTests
{
    private const string Cable = "VB-Audio Virtual Cable", CableA = "VB-Audio Cable A";
    private static AudioDevice Device(string id, string name, string adapter) => new(id, $"{name} ({adapter})", adapter);
    private static readonly AudioDevice
        Speaker = Device("s", "Speakers", "Realtek(R) Audio"),
        Input = Device("c", "CABLE Input", Cable),
        Input16 = Device("c16", "CABLE In 16ch", Cable),
        InputA = Device("a", "CABLE-A Input", CableA),
        Renamed = Device("c", "My microphone", Cable);

    [Fact]
    public void Without_a_cable_nothing_is_chosen()
    {
        Assert.Null(DeviceChoice.Resolve([], null).Device);
        var choice = DeviceChoice.Resolve([Speaker], null);
        Assert.Null(choice.Device);                        // speakers are never an automatic choice
        Assert.Contains("VB-CABLE", choice.Problem);
    }

    [Fact]
    public void One_cable_is_chosen_even_if_it_was_renamed()
    {
        Assert.Equal(Input, DeviceChoice.Resolve([Speaker, Input], null).Device);
        Assert.Equal(Renamed, DeviceChoice.Resolve([Speaker, Renamed], null).Device);
        Assert.Equal(Input, DeviceChoice.Resolve([Speaker, Input16, Input], null).Device);
        Assert.True(Device("x", "CABLE Input", "2- " + Cable).IsVirtualCable);
        Assert.False(Device("x", "CABLE Input", "Some other product").IsVirtualCable);     // only the name looks like it
    }

    [Fact]
    public void Several_cables_need_a_choice()
    {
        var choice = DeviceChoice.Resolve([Input, InputA], null);
        Assert.Null(choice.Device);
        Assert.Contains("Several", choice.Problem);
        Assert.Equal(InputA, DeviceChoice.Resolve([Input, InputA], InputA.Id).Device);
    }

    [Fact]
    public void Missing_saved_device_is_never_replaced()
    {
        var choice = DeviceChoice.Resolve([Speaker, Input], "gone", "Headset");
        Assert.Null(choice.Device);
        Assert.Contains("\"Headset\"", choice.Problem);
        Assert.Equal(Speaker, DeviceChoice.Resolve([Speaker, Input], "gone", "Headset", "speak").Device);
    }

    [Fact]
    public void Requested_device_must_be_clear()
    {
        Assert.Equal(Input, DeviceChoice.Resolve([Speaker, Input], null, null, "2").Device);
        Assert.Equal(Speaker, DeviceChoice.Resolve([Speaker, Input], null, null, "SPEAKERS").Device);
        Assert.Null(DeviceChoice.Resolve([Input, InputA], null, null, "cable").Device);
        Assert.Null(DeviceChoice.Resolve([Input], null, null, "9").Device);
    }

    [Fact]
    public void Recording_side_belongs_to_the_same_cable()
    {
        AudioDevice mic = Device("m", "Microphone", "Realtek(R) Audio"), output = Device("o", "CABLE Output", Cable),
            outputA = Device("oa", "CABLE-A Output", CableA);
        Assert.Equal(output, DeviceChoice.RecordingSide(Input, [mic, outputA, output]).Device);
        Assert.Equal(outputA, DeviceChoice.RecordingSide(InputA, [mic, outputA, output]).Device);
        Assert.Equal(output, DeviceChoice.RecordingSide(Renamed, [output]).Device);
        Assert.Null(DeviceChoice.RecordingSide(Input, [mic, outputA]).Device);
        Assert.Null(DeviceChoice.RecordingSide(Input, [output, Device("o2", "Second", Cable)]).Device);
    }

    [Fact]
    public void Output_is_set_up_before_the_phone()
    {
        var first = ReceiverStatus.Describe(ReceiverState.Waiting, null, null, "No virtual cable was found.");
        Assert.Contains("Step 1", first.Title);
        Assert.Equal("No virtual cable was found.", first.Detail);
        Assert.False(first.CanPair);
        Assert.False(first.CanTest);

        var second = ReceiverStatus.Describe(ReceiverState.Waiting, null, null, null);     // the cable appeared
        Assert.Contains("Step 2", second.Title);
        Assert.True(second.CanPair);
        Assert.True(second.CanTest);
        Assert.Equal("Waiting", ReceiverStatus.Describe(ReceiverState.Waiting, null, "Phone", null).Title);
    }

    [Fact]
    public void Problems_are_shown_before_good_news()
    {
        Assert.Equal("Sound problem", ReceiverStatus.Describe(ReceiverState.Live, null, "Phone", "Unplugged.").Title);
        Assert.Equal(StatusMood.Attention, ReceiverStatus.Describe(ReceiverState.Waiting, null, "Phone", "Unplugged.").Mood);
        Assert.Equal("Damaged.", ReceiverStatus.Describe(ReceiverState.Waiting, null, null, null, "Damaged.").Detail);
        var live = ReceiverStatus.Describe(ReceiverState.Live, null, "Phone", null);
        Assert.Equal(StatusMood.Good, live.Mood);
        Assert.False(live.CanTest);                        // the test needs the device for itself
    }
}
