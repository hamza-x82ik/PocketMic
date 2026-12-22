using System.Buffers.Binary;
using System.Text.Json;
using PocketMic.Core.Protocol;
using Xunit;

namespace PocketMic.Tests;

public class ProtocolTests
{
    private static readonly JsonElement Fixtures =
        JsonDocument.Parse(File.ReadAllText(Path.Combine(AppContext.BaseDirectory, "frames.json"))).RootElement;

    public static TheoryData<string> FrameNames =>
        [.. Fixtures.GetProperty("frames").EnumerateArray().Select(f => f.GetProperty("name").GetString()!)];

    private static JsonElement Get(string name) =>
        Fixtures.GetProperty("frames").EnumerateArray().Single(f => f.GetProperty("name").GetString() == name);

    private static byte[] Bytes(JsonElement fixture) => Convert.FromHexString(fixture.GetProperty("hex").GetString()!);

    [Theory, MemberData(nameof(FrameNames))]
    public async Task Fixture_is_read_and_reencoded_identically(string name)
    {
        var fixture = Get(name);
        byte[] bytes = Bytes(fixture);
        var frame = await new FrameReader(new TrickleStream(bytes, 7)).ReadAsync(TestContext.Current.CancellationToken);
        Assert.NotNull(frame);
        Assert.Equal(fixture.GetProperty("type").GetInt32(), (int)frame.Value.Type);
        Assert.Equal(bytes, FrameWriter.Encode(frame.Value.Type, frame.Value.Payload.Span));
    }

    [Theory]
    [InlineData("audio_48000"), InlineData("audio_44100"), InlineData("audio_16000")]
    [InlineData("audio_sequence_last"), InlineData("audio_sequence_wrapped")]
    public void Audio_fixture_has_expected_header_and_samples(string name)
    {
        var fixture = Get(name);
        int samples = fixture.GetProperty("samples").GetInt32();
        var header = AudioHeader.Parse(Bytes(fixture).AsSpan(5), samples, out var pcm);
        Assert.Equal(fixture.GetProperty("sequence").GetUInt32(), header.Sequence);
        Assert.Equal(fixture.GetProperty("sampleIndex").GetUInt64(), header.SampleIndex);
        var decoded = new short[samples];
        for (int i = 0; i < samples; i++) decoded[i] = BinaryPrimitives.ReadInt16LittleEndian(pcm[(i * 2)..]);
        if (!name.Contains("sequence"))
            for (int i = 0; i < samples; i++) Assert.Equal(i * 131 % 65536 - 32768, decoded[i]);
        Assert.Equal(Bytes(fixture)[5..], AudioHeader.Encode(header.Sequence, header.SampleIndex, decoded));
    }

    [Fact]
    public async Task Hello_fixture_decodes_with_unicode_name()
    {
        var frame = await new FrameReader(new MemoryStream(Bytes(Get("hello")))).ReadAsync(TestContext.Current.CancellationToken);
        var hello = MessageJson.Decode(frame!.Value, MessageJson.Default.HelloMessage);
        Assert.Equal("Téléphone", hello.DeviceName);
        Assert.Equal(480, AudioFormat.FromHello(hello)!.Value.SamplesPerFrame);
        Assert.DoesNotContain("123456", hello.ToString());
        Assert.Null(AudioFormat.FromHello(hello with { SampleRate = 22050 }));
        Assert.Null(AudioFormat.FromHello(hello with { Channels = 2 }));
    }

    [Fact]
    public async Task Invalid_lengths_are_rejected()
    {
        foreach (var f in Fixtures.GetProperty("invalid").EnumerateArray())
            await Assert.ThrowsAsync<ProtocolException>(async () => await new FrameReader(new MemoryStream(Bytes(f))).ReadAsync());
    }

    [Fact]
    public async Task Joined_frames_are_split_and_truncated_frames_fail()
    {
        byte[] both = [.. Bytes(Get("ping")), .. Bytes(Get("mute_on"))];
        var reader = new FrameReader(new MemoryStream(both));
        var ct = TestContext.Current.CancellationToken;
        Assert.Equal(MessageType.Ping, (await reader.ReadAsync(ct))!.Value.Type);
        Assert.Equal(MessageType.Mute, (await reader.ReadAsync(ct))!.Value.Type);
        Assert.Null(await reader.ReadAsync(ct));
        await Assert.ThrowsAsync<EndOfStreamException>(async () =>
            await new FrameReader(new MemoryStream(both[..^40][..3])).ReadAsync());
        await Assert.ThrowsAsync<EndOfStreamException>(async () =>
            await new FrameReader(new MemoryStream(both[..10])).ReadAsync());
    }

    /// <summary>Delivers only a few bytes per read, like a slow network.</summary>
    private sealed class TrickleStream(byte[] data, int step) : MemoryStream(data)
    {
        public override ValueTask<int> ReadAsync(Memory<byte> buffer, CancellationToken ct = default) =>
            base.ReadAsync(buffer[..Math.Min(step, buffer.Length)], ct);
    }
}
