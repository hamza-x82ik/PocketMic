using PocketMic.Core.Server;

namespace PocketMic.App.Ui;

/// <summary>What the user has to do or to know now. The first one that fits counts.</summary>
internal enum Stage { NeedsCable, NeedsOutput, NeedsPhone, OutputProblem, PairingProblem, Live, Muted, Lost, Waiting }

/// <summary>
/// Everything the main window shows, as plain values. This is the only place that decides what
/// the user is told, so it can be tested without a sound device and without a phone.
/// </summary>
/// <param name="Phone">Name of the paired phone, or null.</param>
/// <param name="Output">Full name of the chosen sound output, or null if none was ever chosen.</param>
internal record MainFacts(ReceiverState State, string? Phone, bool Bluetooth, string? Output, int BoostDb)
{
    /// <summary>The chosen output is a virtual cable. Call apps can only use such an output.</summary>
    public bool IsCable { get; init; } = true;

    /// <summary>Windows has a virtual cable, chosen or not.</summary>
    public bool CableInstalled { get; init; } = true;

    /// <summary>Why no sound can be played, or null.</summary>
    public string? OutputProblem { get; init; }

    /// <summary>The chosen output is not in the list of Windows any more.</summary>
    public bool OutputMissing { get; init; }

    /// <summary>Something about the saved pairing that the user should know.</summary>
    public string? PairingProblem { get; init; }

    /// <summary>A forgotten phone could come back after a restart. Then Forget must stay possible.</summary>
    public bool ForgetIncomplete { get; init; }

    /// <summary>The connection broke a moment ago and nobody ended it. The phone may come back.</summary>
    public bool Lost { get; init; }
    public bool WasMuted { get; init; }

    /// <summary>Connected and not muted, but only silence has arrived for some seconds.</summary>
    public bool Silent { get; init; }
    public bool Testing { get; init; }

    // From AudioOutput.Describe. A code would be better than words, see BACKEND_REQUIREMENTS.md.
    public bool OutputInUse => OutputProblem?.Contains("exclusively") == true;

    public bool Connected => State != ReceiverState.Waiting;

    public Stage Stage =>
        Connected ? OutputProblem is not null ? Stage.OutputProblem : State == ReceiverState.Muted ? Stage.Muted : Stage.Live
        : Output is null ? CableInstalled ? Stage.NeedsOutput : Stage.NeedsCable
        : OutputProblem is not null ? Phone is null ? Stage.NeedsOutput : Stage.OutputProblem
        : PairingProblem is not null ? Stage.PairingProblem
        : Phone is null ? Stage.NeedsPhone
        : Lost ? Stage.Lost : Stage.Waiting;

    /// <summary>The steps are shown instead of the way of the sound.</summary>
    public bool Setup => Stage is Stage.NeedsCable or Stage.NeedsOutput or Stage.NeedsPhone || (Stage == Stage.PairingProblem && Phone is null);

    public Mood Mood => Stage switch
    {
        Stage.Live => Mood.Live,
        Stage.Muted => Mood.Muted,
        Stage.OutputProblem or Stage.PairingProblem or Stage.Lost => Mood.Attention,
        _ => Mood.Idle,
    };

    public string Transport => Bluetooth ? "Bluetooth" : "Wi-Fi";
    private string PhoneName => Phone ?? "the phone";

    /// <summary>"CABLE Input (VB-Audio Virtual Cable)" is too long for most places.</summary>
    public string ShortOutput => Shorten(Output ?? "the output");

    public static string Shorten(string device) => device.IndexOf(" (", StringComparison.Ordinal) is > 0 and var end ? device[..end] : device;

    public string Title => Stage switch
    {
        Stage.NeedsCable => "Set up sound output",
        Stage.NeedsOutput => "Choose where sound goes",
        Stage.NeedsPhone => "No phone paired",
        Stage.OutputProblem => OutputInUse ? "Audio output in use" : "Audio output unavailable",
        Stage.PairingProblem => "Pairing problem",
        Stage.Live => "Live",
        Stage.Muted => "Muted",
        Stage.Lost => "Connection lost",
        _ => $"Waiting for {Phone}",
    };

    public virtual string Detail => Stage switch
    {
        Stage.NeedsCable => "Windows needs a virtual cable before other apps can use your phone as a microphone.",
        Stage.NeedsOutput => OutputProblem ?? "Pick CABLE Input so call apps can hear your phone.",
        Stage.NeedsPhone => "Sound output is ready. Pair your phone to finish.",
        Stage.OutputProblem => (Connected ? $"{PhoneName} is connected, but its sound has nowhere to go. " : "") + (
            OutputInUse ? "Another app has taken sole control of it. Close that app or choose another output."
            : OutputMissing ? "Choose an output again. Duovaaz won\u2019t pick one for you." : OutputProblem),
        Stage.PairingProblem => PairingProblem!,
        Stage.Live => Silent ? $"{PhoneName} is connected, but no sound is arriving. Check the phone." : $"Receiving {PhoneName} over {Transport}.",
        Stage.Muted => $"{PhoneName} is connected and muted. Unmute on the phone.",
        Stage.Lost => $"Waiting for {Phone} to come back." + (WasMuted ? " It was muted." : ""),
        _ => "Tap Start on your phone.",
    };

    /// <summary>The one next step, as a button in the status band.</summary>
    public virtual string? NextStep => Stage switch
    {
        Stage.NeedsCable => "&Open VB-Audio\u2019s website",
        Stage.NeedsOutput => "&Choose output",
        Stage.NeedsPhone => "&Pair phone",
        Stage.PairingProblem when Setup => "&Pair phone",
        _ => null,
    };

    /// <summary>The phone can only be paired if it could then be used, and never during a session.</summary>
    public bool CanPair => !Connected && Output is not null && OutputProblem is null;
    public bool CanTest => CanPair && !Testing;

    public string? WhyNoTest =>
        Connected ? "To test the path, stop on the phone first. The test never plays into a call."
        : Output is null || OutputProblem is not null ? "To test the path, choose an output first." : null;

    // The way of the sound
    public string PhoneDetail => State switch
    {
        ReceiverState.Muted => "Muted on the phone",
        ReceiverState.Live => "Sending",
        _ => Lost ? "Out of reach" : "Start is on the phone",
    };

    public string LinkName => Connected || Lost ? Transport : "Wi-Fi and Bluetooth";
    public virtual string LinkDetail => Connected ? "Connected, encrypted" : Lost ? "Lost" : "Listening for your phone";

    public string OutputName => ShortOutput + (OutputMissing ? " is missing" : "");
    public string OutputDetail =>
        OutputMissing ? "Your saved output is gone"
        : OutputInUse ? "Locked by another app"
        : OutputProblem is not null ? "Not working right now"
        : IsCable ? "Sound output, a separate virtual cable" : "Not a virtual cable. Call apps can\u2019t use it.";

    /// <summary>The name of the icon next to the clock and in the title bar.</summary>
    public string IconName => Mood switch { Mood.Live => "live", Mood.Muted => "muted", Mood.Attention => "problem", _ => "waiting" };
}
