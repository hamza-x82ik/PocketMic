using System.Text;
using PocketMic.Cli;
using PocketMic.Core.Audio;
using PocketMic.Core.Security;
using PocketMic.Core.Server;
using QRCoder;

Console.OutputEncoding = Encoding.UTF8;
string command = args.FirstOrDefault() ?? "help";
string? Option(string name) => Array.IndexOf(args, name) is >= 0 and var i && i + 1 < args.Length ? args[i + 1] : null;

try
{
    return await RunCommand();
}
catch (Exception e) when (e is IOException or UnauthorizedAccessException or System.Security.Cryptography.CryptographicException)
{
    Console.Error.WriteLine(e.Message);
    return 1;
}

async Task<int> RunCommand()
{
    switch (command)
    {
        case "devices": return ListDevices();
        case "selftest": return await SelfTest();
        case "run": return await RunReceiver();
        case "forget": return Forget();
        default:
            Console.WriteLine("""
                Duovaaz console receiver

                  duovaaz-cli devices                    list sound devices
                  duovaaz-cli selftest [--device TEXT]   play a test tone and check that it arrives
                  duovaaz-cli run [--device TEXT] [--pair] [--gain DB] [--port N]
                                                           receive audio from the phone
                  duovaaz-cli forget                     revoke the paired phone

                --device takes part of a device name or its number from "devices".
                Without it, the virtual cable is used if there is exactly one.
                """);
            return command is "help" or "--help" ? 0 : 2;
    }
}

int Forget()
{
    // A running receiver keeps the phone in its memory. Deleting only the file would not lock it out.
    using var folder = DataFolderLock.TryAcquire(AppPaths.DefaultDataFolder);
    if (folder is null)
    {
        Console.Error.WriteLine("Nothing was changed, because Duovaaz is running. Use Forget phone in its window, or quit it first.");
        return 1;
    }
    if (new DeviceStore(AppPaths.DefaultDataFolder).Forget())
    {
        Console.WriteLine("The paired phone was forgotten. It cannot connect until it is paired again.");
        return 0;
    }
    Console.Error.WriteLine("The pairing file could not be deleted, so the phone can still connect. Close programs that may use it and try again.");
    return 1;
}

int ListDevices()
{
    var playback = AudioDevices.Playback();
    Console.WriteLine("Playback devices (Duovaaz plays into one of these):");
    for (int i = 0; i < playback.Count; i++)
        Console.WriteLine($"  {i + 1}. {playback[i].Name}{(playback[i].IsVirtualCable ? "   <- recommended" : "")}");
    Console.WriteLine("Recording devices (voice apps record from one of these):");
    foreach (var d in AudioDevices.Recording()) Console.WriteLine($"  -  {d.Name}");
    if (!playback.Any(d => d.IsVirtualCable))
        Console.WriteLine("\nVB-CABLE was not found. Get it from https://vb-audio.com/Cable/");
    return 0;
}

AudioDevice? ChooseDevice(string? savedId, string? savedName)
{
    var choice = DeviceChoice.Resolve(AudioDevices.Playback(), savedId, savedName, Option("--device"));
    if (choice.Problem is { } problem) Console.Error.WriteLine(problem + " Use --device, see \"duovaaz-cli devices\".");
    return choice.Device;
}

async Task<int> SelfTest()
{
    if (ChooseDevice(null, null) is not { } device) return 1;
    var pipeline = new PlaybackPipeline();
    using var output = new AudioOutput(pipeline, Console.WriteLine);
    var sound = new SoundControl(pipeline, output);
    sound.SelectDevice(device.Id);
    output.Start();
    double level = double.TryParse(Option("--level"), out double l) ? l : -20;
    var result = await RoutingTest.RunAsync(sound, output, device, level);
    Console.WriteLine($"Played into:   {device.Name}");
    Console.WriteLine($"Recorded from: {result.RecordedFrom}");
    Console.WriteLine($"Level {result.LevelDb:F1} dB, purity {result.Purity:P1}");
    Console.WriteLine((result.Passed ? "PASS: " : "FAIL: ") + result.Message);
    if (result.Passed && !device.IsVirtualCable)
        Console.WriteLine("Note: this is not a virtual cable, so voice apps cannot record from it.");
    return result.Passed ? 0 : 1;
}

async Task<int> RunReceiver()
{
    // The test sink replaces only the sound card. Network, TLS and buffering are the real ones.
    bool testSink = args.Contains("--test-sink");
    int? port = int.TryParse(Option("--port"), out int p) ? p : null;
    TestSink? sink = null;
    var trace = Option("--trace") is null ? null : new EventTrace();
    using var host = new ReceiverHost(port: port, createOutput: testSink ? pipeline => sink = new TestSink(pipeline) : null);
    var settings = host.Settings;
    if (float.TryParse(Option("--gain"), out float gain)) settings = settings with { GainDb = gain };

    if (sink is not null)
    {
        sink.Server = host.Server;
        if (trace is not null)
        {
            sink.Trace = trace;
            // For control measurements: "--hold listening:300" makes this step 300 ms slower, "sink" the sound card.
            string[] hold = (Option("--hold") ?? ":0").Split(':');
            if (hold[0] == "sink") sink.StartDelayMs = int.Parse(hold[1]);
            host.Server.TestPoint = at =>
            {
                trace.Add(at);
                if (at == hold[0]) Thread.Sleep(int.Parse(hold[1]));
                if (at == "closing") File.WriteAllLines(Option("--trace")!, trace.Lines());
            };
            host.Server.FrameArrived = number => trace.Add("arrived", number, (long)(host.Server.CurrentSession?.Buffer.DepthMs ?? 0));
        }
        Console.WriteLine("TEST SINK: audio is measured, not played.");
    }
    else
    {
        if (ChooseDevice(settings.OutputDeviceId, settings.OutputDeviceName) is not { } device) return 1;
        settings = settings with { OutputDeviceId = device.Id, OutputDeviceName = device.Name };
        Console.WriteLine($"Output: {device.Name}");
        if (!device.IsVirtualCable)
            Console.WriteLine("Warning: this is not a virtual cable. Your voice will be audible and voice apps will not hear it.");
    }
    host.SaveSettings(settings);
    host.LogLine += Console.WriteLine;
    using var stop = new CancellationTokenSource();
    Console.CancelKeyPress += (_, e) => { e.Cancel = true; stop.Cancel(); };
    if (int.TryParse(Option("--seconds"), out int seconds)) stop.CancelAfter(TimeSpan.FromSeconds(seconds));
    host.Start();
    await Task.Delay(500);

    foreach (var a in TcpTransport.LocalAddresses()) Console.WriteLine($"Address: {a.Address}:{host.WiFi.Port}  ({a.Adapter})");
    if (args.Contains("--pair") || host.Devices.Device is null)
    {
        // The QR code also carries the Bluetooth address, which takes a moment to find.
        for (int i = 0; i < 15 && host.Settings.BluetoothEnabled && host.Bluetooth.Address is null; i++) await Task.Delay(100);
        var (offer, uri) = host.OpenPairing();
        if (testSink) Console.WriteLine("TEST-PAIR " + uri);
        using var qr = QRCodeGenerator.GenerateQrCode(uri, QRCodeGenerator.ECCLevel.L);
        Console.WriteLine(new AsciiQRCode(qr).GetGraphicSmall(invert: true));
        Console.WriteLine($"Scan this with Duovaaz on the phone (5 minutes), or type the code {offer.Code} (2 minutes).");
        Console.WriteLine($"Certificate fingerprint:\n  {host.Identity.FingerprintText}");
    }
    Console.WriteLine("Press Ctrl+C to stop.");

    try
    {
        while (true)
        {
            await Task.Delay(sink is null ? 1000 : 100, stop.Token);
            if (sink is not null)
            {
                foreach (string line in sink.TakeReports()) Console.WriteLine(line);
                continue;
            }
            if (host.Server.CurrentSession is not { } s) continue;
            var level = host.Pipeline.TakeLevel();
            Console.WriteLine($"{host.Server.State,-6} {AudioLevel.ToDb(level.Peak),6:F1} dB{(level.Clipped ? " CLIP" : "")}  buffer {s.Buffer.DepthMs:F0}/{s.Buffer.TargetMs:F0} ms  "
                  + $"round trip {s.RoundTripMs:F1} ms  gaps {s.MissingFrames}  underflows {s.Buffer.Underflows}  clock {host.Pipeline.CorrectionPpm:F0} ppm");
        }
    }
    catch (OperationCanceledException) { }
    return 0;
}
