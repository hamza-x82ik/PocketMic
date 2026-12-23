using System.Runtime.InteropServices;

namespace PocketMic.App.Ui;

/// <summary>The menu of the icon next to the clock. A normal Windows menu in the colours of the design.</summary>
internal sealed partial class TrayMenu : ContextMenuStrip
{
    private readonly ToolStripMenuItem _status = new() { Enabled = false }, _disconnect;

    public TrayMenu(Action open, Action disconnect, Action quit)
    {
        _disconnect = new ToolStripMenuItem("&Disconnect phone", null, (_, _) => disconnect());
        ShowImageMargin = false;
        Items.AddRange([
            _status, new ToolStripSeparator(),
            new ToolStripMenuItem("&Open PocketMic", null, (_, _) => open()), _disconnect, new ToolStripMenuItem("&Quit", null, (_, _) => quit()),
        ]);
        if (SystemInformation.HighContrast) return;
        Renderer = new Look();
        Padding = new Padding(6);
        foreach (ToolStripItem item in Items)
        {
            item.Font = Fonts.Get(item == _status ? TextSize.Supporting : TextSize.Body, false, DeviceDpi);
            if (item is ToolStripMenuItem) item.Padding = new Padding(4, this.Px(6), 4, this.Px(6));
        }
    }

    public void Show(MainFacts facts)
    {
        string text = "PocketMic: " + facts.Title.Replace("&", "&&");
        if (_status.Text != text) _status.Text = text;
        _disconnect.Enabled = facts.Connected;
    }

    protected override void OnHandleCreated(EventArgs e)
    {
        base.OnHandleCreated(e);
        int round = 2;
        _ = DwmSetWindowAttribute(Handle, 33, in round, sizeof(int));    // DWMWA_WINDOW_CORNER_PREFERENCE, Windows 11
    }

    [LibraryImport("dwmapi.dll")]
    private static partial int DwmSetWindowAttribute(nint window, int attribute, in int value, int size);

    private sealed class Look : ToolStripRenderer
    {
        protected override void OnRenderToolStripBackground(ToolStripRenderEventArgs e) => e.Graphics.Clear(Palette.Current.Card);

        protected override void OnRenderMenuItemBackground(ToolStripItemRenderEventArgs e)
        {
            if (!e.Item.Selected || !e.Item.Enabled) return;
            Shapes.Smooth(e.Graphics);
            using var shape = Shapes.Rounded(new RectangleF(2, 0, e.Item.Width - 4, e.Item.Height), 6);
            using var fill = new SolidBrush(Palette.Current.Raised);
            e.Graphics.FillPath(fill, shape);
        }

        protected override void OnRenderItemText(ToolStripItemTextRenderEventArgs e)
        {
            e.TextColor = e.Item.Enabled ? Palette.Current.Text : Palette.Current.Secondary;
            // The base class would draw a disabled item in its own grey.
            TextRenderer.DrawText(e.Graphics, e.Text, e.TextFont, e.TextRectangle, e.TextColor, e.TextFormat);
        }

        protected override void OnRenderSeparator(ToolStripSeparatorRenderEventArgs e)
        {
            using var line = new SolidBrush(Palette.Current.Raised);
            e.Graphics.FillRectangle(line, 6, e.Item.Height / 2, e.Item.Width - 12, 1);
        }
    }
}
