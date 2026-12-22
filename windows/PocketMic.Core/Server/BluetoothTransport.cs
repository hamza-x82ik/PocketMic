using System.Diagnostics;
using Windows.Devices.Bluetooth;
using Windows.Devices.Bluetooth.Rfcomm;
using Windows.Devices.Radios;
using Windows.Networking.Sockets;

namespace PocketMic.Core.Server;

/// <summary>
/// Offers the PocketMic service over Bluetooth Classic RFCOMM. Windows shows it
/// to paired phones under a fixed UUID. Works without Wi-Fi and internet.
/// </summary>
public sealed class BluetoothTransport(ReceiverServer server, Action<string> log)
{
    public static readonly Guid ServiceUuid = new("7d1f0b52-6c0e-4b7a-9f0a-3c5e8a21d465");
    private static readonly TimeSpan CheckInterval = TimeSpan.FromSeconds(5);

    /// <summary>Null while phones can connect, otherwise why not.</summary>
    public string? Problem { get; private set; } = "Starting.";

    /// <summary>The laptop's Bluetooth address as 12 hex digits, once known.</summary>
    public string? Address { get; private set; }

    public async Task RunAsync(CancellationToken ct)
    {
        while (!ct.IsCancellationRequested)
        {
            try
            {
                await ListenAsync(ct).ConfigureAwait(false);
            }
            catch (OperationCanceledException) { return; }
            catch (Exception e)
            {
                // Windows reports a missing or busy adapter with many different error types.
                SetProblem($"Bluetooth is not available ({e.GetType().Name}, 0x{e.HResult:X8}).");
            }
            try { await Task.Delay(CheckInterval, ct).ConfigureAwait(false); }
            catch (OperationCanceledException) { return; }
        }
    }

    private async Task ListenAsync(CancellationToken ct)
    {
        var adapter = await BluetoothAdapter.GetDefaultAsync().AsTask(ct).ConfigureAwait(false);
        if (adapter is null || !adapter.IsClassicSupported)
        {
            SetProblem("This laptop has no Bluetooth Classic adapter.");
            return;
        }
        Address = adapter.BluetoothAddress.ToString("X12");
        var radio = await adapter.GetRadioAsync().AsTask(ct).ConfigureAwait(false);
        if (radio.State != RadioState.On)
        {
            SetProblem("Bluetooth is turned off in Windows.");
            return;
        }

        var provider = await RfcommServiceProvider.CreateAsync(RfcommServiceId.FromUuid(ServiceUuid))
            .AsTask(ct).ConfigureAwait(false);
        using var listener = new StreamSocketListener();
        listener.ConnectionReceived += (sender, e) => { _ = HandleAsync(e.Socket, ct); };
        await listener.BindServiceNameAsync(
                provider.ServiceId.AsString(), SocketProtectionLevel.BluetoothEncryptionWithAuthentication)
            .AsTask(ct).ConfigureAwait(false);
        provider.StartAdvertising(listener, radioDiscoverable: false);
        Problem = null;
        log("Listening on Bluetooth.");
        try
        {
            while (radio.State == RadioState.On)
            {
                long before = Stopwatch.GetTimestamp();
                var wallBefore = DateTime.UtcNow;
                await Task.Delay(CheckInterval, ct).ConfigureAwait(false);
                // A long gap means the laptop slept. The old registration may be dead, so make a new one.
                if (DateTime.UtcNow - wallBefore > 3 * CheckInterval || Stopwatch.GetElapsedTime(before) > 3 * CheckInterval)
                    return;
            }
        }
        finally
        {
            provider.StopAdvertising();
            Problem = "Restarting Bluetooth.";
        }
    }

    internal async Task HandleAsync(StreamSocket socket, CancellationToken ct)
    {
        using (socket)
        {
            socket.Control.OutboundBufferSizeInBytes = 8 * 1024;
            await using var stream = new DuplexStream(
                socket.InputStream.AsStreamForRead(4096), socket.OutputStream.AsStreamForWrite(0));
            await server.HandleAsync(stream, TransportKind.Bluetooth, ct).ConfigureAwait(false);
        }
    }

    private void SetProblem(string problem)
    {
        if (Problem != problem) log(problem);
        Problem = problem;
    }
}

/// <summary>Joins one stream for reading and one for writing, because TLS needs a single stream.</summary>
public sealed class DuplexStream(Stream input, Stream output) : Stream
{
    public override bool CanRead => true;
    public override bool CanWrite => true;
    public override bool CanSeek => false;
    public override long Length => throw new NotSupportedException();
    public override long Position { get => throw new NotSupportedException(); set => throw new NotSupportedException(); }

    public override int Read(byte[] buffer, int offset, int count) => input.Read(buffer, offset, count);
    public override ValueTask<int> ReadAsync(Memory<byte> buffer, CancellationToken ct = default) => input.ReadAsync(buffer, ct);
    public override Task<int> ReadAsync(byte[] buffer, int offset, int count, CancellationToken ct) =>
        input.ReadAsync(buffer, offset, count, ct);

    public override void Write(byte[] buffer, int offset, int count)
    {
        output.Write(buffer, offset, count);
        output.Flush();
    }

    public override async ValueTask WriteAsync(ReadOnlyMemory<byte> buffer, CancellationToken ct = default)
    {
        await output.WriteAsync(buffer, ct).ConfigureAwait(false);
        await output.FlushAsync(ct).ConfigureAwait(false);
    }

    public override Task WriteAsync(byte[] buffer, int offset, int count, CancellationToken ct) =>
        WriteAsync(buffer.AsMemory(offset, count), ct).AsTask();

    public override void Flush() => output.Flush();
    public override Task FlushAsync(CancellationToken ct) => output.FlushAsync(ct);
    public override long Seek(long offset, SeekOrigin origin) => throw new NotSupportedException();
    public override void SetLength(long value) => throw new NotSupportedException();

    protected override void Dispose(bool disposing)
    {
        if (disposing)
        {
            input.Dispose();
            output.Dispose();
        }
        base.Dispose(disposing);
    }
}
