using System.Buffers.Binary;

namespace PocketMic.Core.Protocol;

/// <summary>Message types from protocol/v1.md, section 3.</summary>
public enum MessageType : byte
{
    Hello = 1,
    Ready = 2,
    Audio = 3,
    Mute = 4,
    Stop = 5,
    Ping = 6,
    Error = 7,
}

/// <summary>The peer sent something that breaks the protocol.</summary>
public sealed class ProtocolException(string message) : Exception(message);

/// <summary>One received message. The payload is only valid until the next read.</summary>
public readonly record struct Frame(MessageType Type, ReadOnlyMemory<byte> Payload);

/// <summary>
/// Reads length-prefixed frames from a stream. One buffer is reused for every
/// frame, so nothing is allocated while audio is flowing.
/// </summary>
public sealed class FrameReader(Stream stream)
{
    public const int MaxLength = 8192;
    private readonly byte[] _buffer = new byte[MaxLength];

    /// <summary>Returns null when the peer closed the connection between two frames.</summary>
    public async ValueTask<Frame?> ReadAsync(CancellationToken ct = default)
    {
        // The header is read on its own so that the length can be checked first.
        int got = await stream.ReadAtLeastAsync(_buffer.AsMemory(0, 4), 4, throwOnEndOfStream: false, ct)
            .ConfigureAwait(false);
        if (got == 0) return null;
        if (got < 4) throw new EndOfStreamException("Connection closed inside a frame header.");

        uint length = BinaryPrimitives.ReadUInt32BigEndian(_buffer);
        if (length is 0 or > MaxLength) throw new ProtocolException($"Invalid frame length {length}.");

        await stream.ReadExactlyAsync(_buffer.AsMemory(0, (int)length), ct).ConfigureAwait(false);
        byte type = _buffer[0];
        if (type is < 1 or > 7) throw new ProtocolException($"Unknown message type {type}.");
        return new Frame((MessageType)type, _buffer.AsMemory(1, (int)length - 1));
    }
}

public static class FrameWriter
{
    public static byte[] Encode(MessageType type, ReadOnlySpan<byte> payload)
    {
        int length = payload.Length + 1;
        if (length > FrameReader.MaxLength) throw new ArgumentException("Payload is too large.", nameof(payload));
        var frame = new byte[4 + length];
        BinaryPrimitives.WriteUInt32BigEndian(frame, (uint)length);
        frame[4] = (byte)type;
        payload.CopyTo(frame.AsSpan(5));
        return frame;
    }
}

/// <summary>The binary header at the start of every AUDIO payload.</summary>
public readonly record struct AudioHeader(uint Sequence, ulong SampleIndex)
{
    public const int Size = 12;

    /// <summary>Splits an AUDIO payload into its header and little-endian PCM16 bytes.</summary>
    public static AudioHeader Parse(ReadOnlySpan<byte> payload, int expectedSamples, out ReadOnlySpan<byte> pcm)
    {
        if (payload.Length != Size + expectedSamples * 2)
            throw new ProtocolException($"AUDIO payload is {payload.Length} bytes, expected {Size + expectedSamples * 2}.");
        pcm = payload[Size..];
        return new AudioHeader(
            BinaryPrimitives.ReadUInt32BigEndian(payload),
            BinaryPrimitives.ReadUInt64BigEndian(payload[4..]));
    }

    public static byte[] Encode(uint sequence, ulong sampleIndex, ReadOnlySpan<short> samples)
    {
        var payload = new byte[Size + samples.Length * 2];
        BinaryPrimitives.WriteUInt32BigEndian(payload, sequence);
        BinaryPrimitives.WriteUInt64BigEndian(payload.AsSpan(4), sampleIndex);
        for (int i = 0; i < samples.Length; i++)
            BinaryPrimitives.WriteInt16LittleEndian(payload.AsSpan(Size + i * 2), samples[i]);
        return payload;
    }
}
