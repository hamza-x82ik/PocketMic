using System.Diagnostics;

namespace PocketMic.Cli;

/// <summary>
/// Notes when something happened in the test receiver, for the search for lost sound. It holds times
/// and counts, but no sound, names, addresses or codes. When it is full, it stops.
/// The clock is the one that Java's System.nanoTime uses on Windows, so both programs can be compared.
/// </summary>
internal sealed class EventTrace(int capacity = 5000)
{
    private readonly Lock _lock = new();
    private readonly List<string> _notes = new(capacity);

    public void Add(string what, long number = 0, long extra = 0)
    {
        long at = Stopwatch.GetTimestamp();
        lock (_lock)
            if (_notes.Count < capacity) _notes.Add($"{(long)(at * (1e9 / Stopwatch.Frequency))} 0 receiver {what} {number} {extra}");
    }

    public string[] Lines() { lock (_lock) return [.. _notes]; }
}
