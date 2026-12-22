using PocketMic.Core.Audio;

namespace PocketMic.App;

/// <summary>A horizontal level meter from -60 dB to 0 dB. It turns red when the sound is too loud.</summary>
internal sealed class LevelBar : Control
{
    private double _shown;
    private bool _clipped;

    public LevelBar()
    {
        SetStyle(ControlStyles.OptimizedDoubleBuffer | ControlStyles.AllPaintingInWmPaint | ControlStyles.UserPaint, true);
        AccessibleName = "Audio level";
        AccessibleRole = AccessibleRole.ProgressBar;
    }

    public void Show(AudioLevel level)
    {
        double target = Math.Clamp((AudioLevel.ToDb(level.Peak) + 60) / 60, 0, 1);
        double next = target > _shown ? target : Math.Max(target, _shown - 0.06);   // falls slowly, easier to read
        if (Math.Abs(next - _shown) < 0.001 && _clipped == level.Clipped) return;
        _shown = next;
        _clipped = level.Clipped;
        Invalidate();
    }

    protected override void OnPaint(PaintEventArgs e)
    {
        e.Graphics.Clear(SystemColors.ControlDark);
        using var brush = new SolidBrush(_clipped ? Color.Firebrick : Color.SeaGreen);
        e.Graphics.FillRectangle(brush, 0, 0, (int)(Width * _shown), Height);
    }
}
