using System.Runtime.ExceptionServices;
using PocketMic.App.Ui;
using PocketMic.Core.Server;
using Xunit;

namespace PocketMic.Tests;

/// <summary>What the window tells the user. No sound device and no phone is needed for this.</summary>
public class FactsTests
{
    private static readonly MainFacts Paired = new(ReceiverState.Waiting, "Phone", false, "CABLE Input (VB-Audio Virtual Cable)", 0);

    [Fact]
    public void OnlyRealLiveLooksLive()
    {
        foreach (var state in Enum.GetValues<ReceiverState>())
            foreach (string? problem in new[] { null, "gone" })
                foreach (bool lost in new[] { false, true })
                {
                    var facts = Paired with { State = state, OutputProblem = problem, Lost = lost };
                    bool live = state == ReceiverState.Live && problem is null;
                    Assert.Equal(live, facts.Mood == Mood.Live);
                    Assert.Equal(live, facts.Title == "Live");
                    Assert.Equal(live, facts.IconName == "live");
                }
    }

    [Fact]
    public void SetupGoesFromTheCableToTheOutputToThePhone()
    {
        var nothing = Paired with { Phone = null, Output = null, CableInstalled = false };
        Assert.Equal(Stage.NeedsCable, nothing.Stage);
        Assert.Equal(Stage.NeedsOutput, (nothing with { CableInstalled = true }).Stage);
        Assert.Equal(Stage.NeedsPhone, (Paired with { Phone = null }).Stage);
        Assert.Equal(Stage.Waiting, Paired.Stage);
    }

    [Fact]
    public void APhoneIsNeverPairedWithoutAWorkingOutputOrDuringASession()
    {
        Assert.True(Paired.CanPair);
        Assert.False((Paired with { Output = null }).CanPair);
        Assert.False((Paired with { OutputProblem = "gone" }).CanPair);
        Assert.False((Paired with { State = ReceiverState.Live }).CanPair);
        Assert.False((Paired with { State = ReceiverState.Muted }).CanTest);
        Assert.False((Paired with { Testing = true }).CanTest);
    }

    [Fact]
    public void AnUnfinishedForgetIsShownBeforeANewPairing()
    {
        var facts = Paired with { Phone = null, ForgetIncomplete = true, PairingProblem = "Press Forget phone once more." };
        Assert.Equal(Mood.Attention, facts.Mood);
        Assert.Equal("Press Forget phone once more.", facts.Detail);
    }

    [Fact]
    public void ALostConnectionRemembersTheMute() =>
        Assert.EndsWith("It was muted.", (Paired with { Lost = true, WasMuted = true }).Detail);
}

/// <summary>The real window with real buttons, in a state that a test chooses.</summary>
public class WindowTests
{
    private static readonly MainFacts Paired = new(ReceiverState.Waiting, "Phone", false, "CABLE Input", 0);
    private static readonly OutputOption[] Outputs = [new("cable", "CABLE Input", "", true), new("speakers", "Speakers", "", false)];

    /// <summary>Windows wants every window on a thread of the kind STA.</summary>
    private static void OnWindow(Action<MicWindow> test)
    {
        ExceptionDispatchInfo? error = null;
        var thread = new Thread(() =>
        {
            try
            {
                using var window = new MicWindow { ShowInTaskbar = false };
                window.View.Show(Paired);
                window.Show();
                Application.DoEvents();
                test(window);
            }
            catch (Exception e) { error = ExceptionDispatchInfo.Capture(e); }
        });
        thread.SetApartmentState(ApartmentState.STA);
        thread.Start();
        Assert.True(thread.Join(TimeSpan.FromSeconds(20)), "The window did not answer.");
        error?.Throw();
    }

    private static IEnumerable<Control> All(Control parent) => parent.Controls.Cast<Control>().SelectMany(c => All(c).Prepend(c));
    private static T Find<T>(Control parent, string text) where T : Control =>
        All(parent).OfType<T>().First(c => c.Visible && c.Text.Replace("&", "") == text);

    [Fact]
    public void TheChooserNeverPicksADeviceByItself() => OnWindow(window =>
    {
        OutputOption? used = null;
        window.Ask(Dialogs.Outputs(Outputs, null, null, o => used = o, () => { }));
        Application.DoEvents();
        Assert.DoesNotContain(All(window.OpenDialog!).OfType<OptionRow>(), o => o.Checked);
        Assert.False(Find<MicButton>(window, "Use this output").Enabled);
        Assert.Null(window.AcceptButton);
        Find<OptionRow>(window, "CABLE Input").PerformClick();
        Find<MicButton>(window, "Use this output").PerformClick();
        Assert.Equal("cable", used?.Id);
    });

    [Fact]
    public void EnterNeverChoosesLoudspeakers() => OnWindow(window =>
    {
        OutputOption? used = null;
        window.Ask(Dialogs.Outputs(Outputs, "cable", null, o => used = o, () => { }));
        Assert.NotNull(window.AcceptButton);
        Find<OptionRow>(window, "Speakers").PerformClick();
        Assert.Null(window.AcceptButton);
        Assert.Contains(All(window), c => c.Visible && c.AccessibleName?.StartsWith("This isn") == true);
        Find<MicButton>(window, "Use anyway").PerformClick();
        Assert.Equal("speakers", used?.Id);
    });

    [Fact]
    public void ADialogHidesThePageAndEscapeClosesIt() => OnWindow(window =>
    {
        bool forgotten = false;
        window.Ask(Dialogs.Forget("Phone", false, () => forgotten = true, () => window.Ask(null)));
        Assert.False(window.View.Visible);
        Assert.Equal("Keep", ((MicButton)window.AcceptButton!).Text.Replace("&", ""));
        window.CancelButton!.PerformClick();
        Assert.Null(window.OpenDialog);
        Assert.True(window.View.Visible);
        Assert.False(forgotten);
    });

    [Fact]
    public void OnlyButtonsThatWorkAreVisible() => OnWindow(window =>
    {
        string[] Shown(MainFacts facts)
        {
            window.View.Show(facts);
            Application.DoEvents();
            return [.. All(window.View).OfType<MicButton>().Where(b => b.Visible).Select(b => b.Text.Replace("&", ""))];
        }
        Assert.Equal(["Open VB-Audio\u2019s website", "Choose an output"], Shown(Paired with { Phone = null, Output = null, CableInstalled = false }));
        Assert.Equal(["Pair phone", "Test microphone path", "Change output"], Shown(Paired with { Phone = null }));
        Assert.DoesNotContain("Pair again", Shown(Paired with { State = ReceiverState.Live }));
        Assert.Contains("Pair again", Shown(Paired));
        Assert.Contains("Forget phone", Shown(Paired with { Phone = null, ForgetIncomplete = true, PairingProblem = "x" }));
    });

    [Fact]
    public void AllPartsFitIntoTheWindow() => OnWindow(window =>
    {
        window.View.ShowDiagnostics(true);
        foreach (var state in Enum.GetValues<ReceiverState>())
        {
            window.View.Show(Paired with { State = state });
            foreach (var part in All(window.View).Where(c => c.Visible))
                Assert.True(part.Parent!.ClientRectangle.Width >= part.Right && part.Left >= 0, $"{part.GetType().Name} {part.Text} is too wide");
        }
    });

    [Fact]
    public void AScrollBarLeavesNoEmptyStripBehind() => OnWindow(window =>
    {
        var band = window.View.Controls[0];
        window.MinimumSize = Size.Empty;
        window.Height = 330;
        Application.DoEvents();
        Assert.True(band.Width < window.ClientSize.Width, "The scroll bar needs its own space.");
        window.FitHeight();
        Application.DoEvents();
        Assert.Equal(window.ClientSize.Width, band.Width);
    });
}
