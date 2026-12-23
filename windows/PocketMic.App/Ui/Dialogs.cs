namespace PocketMic.App.Ui;

/// <summary>A question or an answer that covers the window until it is closed.</summary>
internal sealed class Dialog : Stack
{
    public Dialog(string title, params Control[] parts) : this(title, null, parts) { }

    public Dialog(string title, Glyph? icon, params Control[] parts)
    {
        Fill = OnCard;
        Gap = 12;
        AccessibleRole = AccessibleRole.Dialog;
        AccessibleName = title;
        Add(new Words(title, TextSize.Title, true) { Behind = OnCard, Icon = icon });
        Add(parts);
    }

    /// <summary>Escape presses this button.</summary>
    public required MicButton Cancel { get; init; }

    /// <summary>Enter presses this button. Never one that cannot be undone.</summary>
    public MicButton? Default
    {
        get;
        set
        {
            field = value;
            DefaultChanged?.Invoke();
        }
    }

    public event Action? DefaultChanged;

    /// <summary>Has the keyboard focus at the start.</summary>
    public Control? First { get; init; }

    public static Color OnCard(Palette c) => c.Card;
    public static Words Plain(string text) => new(text) { Behind = OnCard };
    public static Words Quiet(string text) => Words.Quiet(text, OnCard);

    public static MicButton Button(string text, ButtonLook look, Action click)
    {
        var button = new MicButton(text, look, OnCard);
        button.Click += (_, _) => click();
        return button;
    }

    public static ButtonRow Row(params MicButton[] buttons) => new(true, buttons) { Behind = OnCard };
}

/// <param name="Hint">When to use this one.</param>
internal sealed record OutputOption(string Id, string Name, string Hint, bool IsCable);

/// <summary>Every dialog of the program. They only ask and tell. The window decides what happens.</summary>
internal static class Dialogs
{
    /// <param name="picked">The output that is in use now, or null.</param>
    /// <param name="missing">Name of a saved output that is gone.</param>
    public static Dialog Outputs(IReadOnlyList<OutputOption> options, string? picked, string? missing, Action<OutputOption> use, Action close)
    {
        OutputOption? choice = options.FirstOrDefault(o => o.Id == picked);
        Dialog? dialog = null;
        var cancel = Dialog.Button("Cancel", ButtonLook.Soft, close);
        var useIt = Dialog.Button("&Use this output", ButtonLook.Main, () => use(choice!));
        var anyway = Dialog.Button("&Use anyway", ButtonLook.Soft, () => use(choice!));
        var advice = Dialog.Quiet("Send to CABLE Input here. Choose CABLE Output as your microphone in the call.");
        var warning = Note.Make("This isn\u2019t a virtual cable",
            "The phone will pick up its own sound and may howl. Call apps won\u2019t get a microphone.", Dialog.OnCard, Dialog.OnCard);
        var buttons = Dialog.Row(cancel, useIt, anyway);
        var list = new Stack { Fill = Dialog.OnCard, Gap = 4, AccessibleRole = AccessibleRole.Grouping, AccessibleName = "Output" };
        Control first = cancel;
        foreach (var option in options)
        {
            var row = new OptionRow(option.Name, option.Hint) { Checked = option == choice };
            // Windows picks an option as soon as it gets the focus. So without a choice, the focus starts on Cancel.
            if (option == choice) first = row;
            row.CheckedChanged += (_, _) => { if (row.Checked) { choice = option; Update(); } };
            list.Add(row);
        }

        var parts = new List<Control>();
        if (missing is not null)
            parts.Add(new Words($"The output you saved, \u201c{missing}\u201d, is missing. If the virtual cable was removed, install it again.", TextSize.Supporting)
            { Behind = Dialog.OnCard, Ink = c => c.Destructive, Icon = Glyph.Warning });
        parts.Add(options.Count > 0 ? list : Dialog.Plain("Windows has no sound output right now. Connect one, or install the virtual cable."));
        parts.AddRange([advice, warning, buttons]);
        dialog = new Dialog("Send the phone\u2019s sound to", [.. parts]) { Cancel = cancel, First = first };
        Update();
        return dialog;

        void Update()
        {
            bool speakers = choice is { IsCable: false };
            dialog?.SetShown(warning, speakers);
            dialog?.SetShown(advice, !speakers);
            buttons.SetShown(useIt, !speakers);
            buttons.SetShown(anyway, speakers);
            useIt.Enabled = choice is not null;
            buttons.PerformLayout();
            // Enter never picks loudspeakers by accident.
            if (dialog is not null) dialog.Default = speakers || choice is null ? null : useIt;
        }
    }

    public static Dialog TestQuestion(string output, bool isCable, Action run, Action close)
    {
        var cancel = Dialog.Button("&Not now", ButtonLook.Soft, close);
        var play = Dialog.Button("&Play test tone", ButtonLook.Main, run);
        return new Dialog("Test microphone path",
            Dialog.Plain(isCable
                ? $"PocketMic will play a short tone into {output} and listen for it at CABLE Output. An app that is using CABLE Output will hear it."
                : $"PocketMic will play a short tone into {output} and check that Windows really plays it. You will hear it."),
            Dialog.Row(cancel, play)) { Cancel = cancel, Default = play, First = play };
    }

    public static Dialog TestRunning(bool isCable, Action stop)
    {
        var cancel = Dialog.Button("Cancel test", ButtonLook.Soft, stop);
        return new Dialog("Testing\u2026",
            Dialog.Plain(isCable ? "Playing a short tone into the cable and listening at the other end." : "Playing a short tone and checking what Windows plays."),
            new Stripe(), Dialog.Row(cancel)) { Cancel = cancel, First = cancel };
    }

    /// <param name="from">The recording device, for example "CABLE Output".</param>
    public static Dialog TestPassed(string output, string from, double levelDb, bool isCable, Action close)
    {
        var done = Dialog.Button("Done", ButtonLook.Main, close);
        string level = $"{(levelDb < 0 ? "\u2212" : "")}{Math.Abs(levelDb):F0} dB";
        return new Dialog(isCable ? "The cable path works" : "The output works", Glyph.Check,
            Dialog.Plain(isCable ? $"The tone went into {output} and came back from {from} at {level}." : $"Windows played the tone through {output} at {level}."),
            Dialog.Quiet(isCable
                ? "This checks the cable only. It can\u2019t check your phone, or which microphone your call app uses."
                : "Call apps can\u2019t use this output as a microphone. Choose CABLE Input for calls."),
            Dialog.Row(done)) { Cancel = done, Default = done, First = done };
    }

    public static Dialog TestFailed(string title, string text, Action again, Action change, Action close)
    {
        var cancel = Dialog.Button("Close", ButtonLook.Soft, close);
        var repeat = Dialog.Button("&Test again", ButtonLook.Main, again);
        return new Dialog(title, Glyph.Warning, Dialog.Plain(text),
            Dialog.Row(cancel, Dialog.Button("&Change output", ButtonLook.Soft, change), repeat)) { Cancel = cancel, Default = repeat, First = repeat };
    }

    public static Dialog Forget(string phone, bool connected, Action forget, Action close)
    {
        var keep = Dialog.Button("&Keep", ButtonLook.Soft, close);
        return new Dialog($"Forget {phone}?",
            Dialog.Plain((connected ? "This ends the session now. " : "") + "The phone must be paired again before it can connect."),
            Dialog.Row(keep, Dialog.Button("&Forget", ButtonLook.Destructive, forget))) { Cancel = keep, Default = keep, First = keep };
    }

    public static Dialog ForgetFailed(string phone, Action again, Action close)
    {
        var cancel = Dialog.Button("Close", ButtonLook.Soft, close);
        var repeat = Dialog.Button("&Try again", ButtonLook.Main, again);
        return new Dialog($"{phone} wasn\u2019t removed", Glyph.Warning,
            Dialog.Plain("PocketMic couldn\u2019t delete its saved pairing. The phone is disconnected and can\u2019t connect now, but it could connect again after PocketMic restarts."),
            Dialog.Row(cancel, repeat)) { Cancel = cancel, Default = repeat, First = repeat };
    }

    public static Dialog Problem(string title, string text, Action close)
    {
        var ok = Dialog.Button("Close", ButtonLook.Main, close);
        return new Dialog(title, Glyph.Warning, Dialog.Plain(text), Dialog.Row(ok)) { Cancel = ok, Default = ok, First = ok };
    }
}

/// <summary>Shows a dialog in the middle of the window, over a dark picture of what was there before.</summary>
internal sealed class DialogHost : ScrollableControl
{
    private Bitmap? _behind;

    public DialogHost()
    {
        AutoScroll = true;
        SetStyle(ControlStyles.OptimizedDoubleBuffer | ControlStyles.AllPaintingInWmPaint | ControlStyles.UserPaint | ControlStyles.ResizeRedraw, true);
    }

    public Dialog? Current { get; private set; }

    public void Put(Dialog? dialog)
    {
        var before = Current;
        Current = dialog;
        if (dialog is not null) Controls.Add(dialog);
        if (before is null) return;
        Controls.Remove(before);
        // A button of the old dialog may still be handling its click.
        if (IsHandleCreated) BeginInvoke(before.Dispose); else before.Dispose();
    }

    public void ShowBehind(Bitmap picture)
    {
        _behind?.Dispose();
        _behind = picture;
        Invalidate();
    }

    private Size CardSize
    {
        get
        {
            int width = Math.Min(this.Px(430), ClientSize.Width - 2 * this.Px(20)) - 2 * this.Px(20);
            return new Size(width, Current?.HeightFor(width) ?? 0);
        }
    }

    /// <summary>The height that shows the whole dialog with some space around it.</summary>
    public int NeededHeight => CardSize.Height + 4 * this.Px(20);

    protected override void OnLayout(LayoutEventArgs e)
    {
        if (Current is not null)
        {
            var size = CardSize;
            AutoScrollMinSize = new Size(0, NeededHeight);
            int top = Math.Max(2 * this.Px(20), (ClientSize.Height - size.Height) / 2);
            Current.SetBounds((ClientSize.Width - size.Width) / 2, top + AutoScrollPosition.Y, size.Width, size.Height);
        }
        base.OnLayout(e);
        Invalidate();
    }

    protected override void OnPaint(PaintEventArgs e)
    {
        var g = e.Graphics;
        g.Clear(Palette.Current.Background);
        if (_behind is not null) g.DrawImageUnscaled(_behind, 0, 0);
        using (var dark = new SolidBrush(Color.FromArgb(0x88, Color.Black))) g.FillRectangle(dark, ClientRectangle);
        if (Current is null) return;
        Shapes.Smooth(g);
        using var shape = Shapes.Rounded(RectangleF.Inflate(Current.Bounds, this.Px(20), this.Px(20)), this.Px(16));
        using var card = new SolidBrush(Palette.Current.Card);
        g.FillPath(card, shape);
        if (!SystemInformation.HighContrast) return;
        using var edge = new Pen(Palette.Current.Outline, this.Px(2));
        g.DrawPath(edge, shape);
    }

    protected override void Dispose(bool disposing)
    {
        if (disposing) _behind?.Dispose();
        base.Dispose(disposing);
    }
}
