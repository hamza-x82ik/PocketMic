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

        // Two receivers would fight over the network port.
        using var single = new Mutex(true, @"Local\PocketMic.Receiver", out bool isFirst);
        if (!isFirst)
        {
            MessageBox.Show("PocketMic is already running. Look for the microphone icon next to the clock.", "PocketMic");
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
            MessageBox.Show(e.Message, "PocketMic");
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException or CryptographicException)
        {
            MessageBox.Show($"PocketMic could not open its settings folder or identity file.\n\n{e.Message}", "PocketMic",
                MessageBoxButtons.OK, MessageBoxIcon.Error);
        }
    }
}
