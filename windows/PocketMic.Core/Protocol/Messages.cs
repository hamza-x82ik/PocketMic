using System.Text.Json;
using System.Text.Json.Serialization;
using System.Text.Json.Serialization.Metadata;

namespace PocketMic.Core.Protocol;

// These records are the JSON messages from protocol/v1.md, sections 3 and 6.

public sealed record AuthInfo(string Kind, string Value)
{
    /// <summary>Hides the secret if a message is ever printed.</summary>
    public override string ToString() => $"AuthInfo {{ Kind = {Kind} }}";
}

public sealed record HelloMessage(
    int Version, string DeviceId, string DeviceName, AuthInfo Auth,
    string Codec, int SampleRate, int Channels, int FrameMs, bool Muted);

public sealed record ReadyMessage(
    int Version, string ReceiverName, string Codec, int SampleRate, int Channels, int FrameMs,
    [property: JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)] string? Credential)
{
    public override string ToString() => $"ReadyMessage {{ ReceiverName = {ReceiverName} }}";
}

public sealed record MuteMessage(bool Muted);
public sealed record StopMessage(string? Reason);
public sealed record PingMessage(long Id, bool Reply);
public sealed record ErrorMessage(string Code, string Message, bool Retry);

[JsonSourceGenerationOptions(PropertyNamingPolicy = JsonKnownNamingPolicy.CamelCase)]
[JsonSerializable(typeof(HelloMessage))]
[JsonSerializable(typeof(ReadyMessage))]
[JsonSerializable(typeof(MuteMessage))]
[JsonSerializable(typeof(StopMessage))]
[JsonSerializable(typeof(PingMessage))]
[JsonSerializable(typeof(ErrorMessage))]
public sealed partial class MessageJson : JsonSerializerContext
{
    public static byte[] Encode<T>(MessageType type, T message, JsonTypeInfo<T> info) =>
        FrameWriter.Encode(type, JsonSerializer.SerializeToUtf8Bytes(message, info));

    public static T Decode<T>(Frame frame, JsonTypeInfo<T> info) where T : class
    {
        try
        {
            return JsonSerializer.Deserialize(frame.Payload.Span, info)
                ?? throw new ProtocolException($"{frame.Type} message is empty.");
        }
        catch (JsonException)
        {
            // The JSON error text can quote the message, so it is not passed on.
            throw new ProtocolException($"{frame.Type} message is not valid JSON.");
        }
    }
}

/// <summary>The audio format agreed in HELLO and READY.</summary>
public readonly record struct AudioFormat(int SampleRate)
{
    public const int FrameMs = 10;
    public int SamplesPerFrame => SampleRate / 100;

    public static AudioFormat? FromHello(HelloMessage hello) =>
        hello is { Codec: "pcm16", Channels: 1, FrameMs: FrameMs, SampleRate: 48000 or 44100 or 16000 }
            ? new AudioFormat(hello.SampleRate)
            : null;
}
