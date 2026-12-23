using PocketMic.Core.Audio;

namespace PocketMic.Core.Server;

public enum StatusMood { Neutral, Good, Attention }

/// <summary>
/// What the window tells the user, and which buttons make sense. The setup has an
/// order: first the sound output, then the phone. A phone that is paired while there
/// is no output would only be refused.
/// </summary>
public sealed record ReceiverStatus(string Title, string Detail, StatusMood Mood, bool CanPair, bool CanTest)
{
    /// <param name="outputProblem">Null when the selected output device can be used.</param>
    /// <param name="pairedPhone">Name of the paired phone, or null.</param>
    /// <param name="storageProblem">Something about the saved pairing that the user should know.</param>
    public static ReceiverStatus Describe(
        ReceiverState state, SessionInfo? session, string? pairedPhone, string? outputProblem, string? storageProblem = null)
    {
        bool idle = state == ReceiverState.Waiting, canUseOutput = outputProblem is null;
        ReceiverStatus Show(string title, string detail, StatusMood mood) =>
            new(title, detail, mood, CanPair: idle && canUseOutput, CanTest: idle && canUseOutput);

        if (!idle && outputProblem is not null) return Show("Sound problem", outputProblem, StatusMood.Attention);
        return state switch
        {
            ReceiverState.Live => Show("Live", $"{session?.DeviceName} is your microphone over {Transport(session)}.", StatusMood.Good),
            ReceiverState.Muted => Show("Muted", $"{session?.DeviceName} is connected but muted.", StatusMood.Attention),
            _ when outputProblem is not null => Show(
                pairedPhone is null ? "Step 1 of 2: sound output" : "Sound output is missing", outputProblem, StatusMood.Attention),
            _ when storageProblem is not null => Show("Pairing problem", storageProblem, StatusMood.Attention),
            _ when pairedPhone is null => Show("Step 2 of 2: pair your phone", "Choose Pair phone to connect your phone.", StatusMood.Neutral),
            _ => Show("Waiting", $"Press Start in PocketMic on {pairedPhone}.", StatusMood.Neutral),
        };
    }

    public static string Transport(SessionInfo? session) => session?.Transport == TransportKind.Bluetooth ? "Bluetooth" : "Wi-Fi";
}
