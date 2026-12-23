using System.Security.Cryptography;
using PocketMic.Core.Server;

namespace PocketMic.App;

internal static class Program
{
    [STAThread]
    private static void Main()
    {
        ApplicationConfiguration.Initialize();
        Application.SetColorMode(SystemColorMode.System);

        // Two receivers would fight over the network port. The name is older than Duovaaz, so
        // that a copy from before the renaming counts too.
        using var single = new Mutex(true, @"Local\PocketMic.Receiver", out bool isFirst);
        if (!isFirst)
        {
            MessageBox.Show("Duovaaz is already running. Look for the microphone icon next to the clock.", "Duovaaz");
            return;
        }
        try
        {
            using var host = new ReceiverHost();
            using var form = new MainForm(host);
            Application.Run(form);
        }
        catch (ReceiverBusyException e)
        {
            MessageBox.Show(e.Message, "Duovaaz");
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException or CryptographicException)
        {
            MessageBox.Show($"Duovaaz could not open its settings folder or identity file.\n\n{e.Message}", "Duovaaz",
                MessageBoxButtons.OK, MessageBoxIcon.Error);
        }
    }
}
