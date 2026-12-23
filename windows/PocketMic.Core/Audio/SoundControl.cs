namespace PocketMic.Core.Audio;

/// <summary>
/// Decides who may use the sound device: a connected phone, the test tone or nobody.
/// This is the only place that attaches a stream or switches the device on and off, and
/// it does both in one step. So an outdated decision can never overwrite a newer one.
/// A phone always wins: when it connects during the test, the test ends.
/// </summary>
public sealed class SoundControl(PlaybackPipeline pipeline, IAudioOutput output)
{
    private readonly Lock _lock = new();
    private JitterBuffer? _session;
    private TestLease? _test;
    private bool _closed;

    /// <summary>A phone connected. Its sound replaces whatever was playing.</summary>
    public void BeginSession(JitterBuffer buffer)
    {
        TestLease? interrupted;
        lock (_lock)
        {
            if (_closed) return;                     // accepted in the last moment before the program quits
            interrupted = EndTestLocked();
            _session = buffer;
            pipeline.Attach(buffer);
            UpdateLocked();
        }
        interrupted?.Interrupt("The test was stopped because the phone connected.");
    }

    /// <summary>A phone disconnected. Does nothing if a newer connection has already taken over.</summary>
    public void EndSession(JitterBuffer buffer)
    {
        lock (_lock)
        {
            if (_session != buffer) return;
            _session = null;
            pipeline.Detach(buffer);
            UpdateLocked();
        }
    }

    /// <summary>Reserves the device for the test tone. Returns null while it is in use.</summary>
    public TestLease? TryBeginTest()
    {
        lock (_lock)
        {
            if (_session is not null || _test is not null || _closed) return null;
            _test = new TestLease(this);
            UpdateLocked();
            return _test;
        }
    }

    public void SelectDevice(string? id)
    {
        TestLease? interrupted;
        lock (_lock)
        {
            if (output.DeviceId == id) return;
            interrupted = EndTestLocked();
            output.DeviceId = id;
            UpdateLocked();
        }
        interrupted?.Interrupt("The test was stopped because another output device was chosen.");
    }

    /// <summary>The program ends. No new test may start.</summary>
    public void Close()
    {
        TestLease? interrupted;
        lock (_lock)
        {
            _closed = true;
            interrupted = EndTestLocked();
            UpdateLocked();
        }
        interrupted?.Interrupt("The test was stopped because PocketMic was closed.");
    }

    private TestLease? EndTestLocked()
    {
        var test = _test;
        _test = null;
        pipeline.StopTone();
        return test;
    }

    private void UpdateLocked() => output.Active = _session is not null || _test is not null;

    /// <summary>The right to play the test tone. Dispose gives it back, also after an error.</summary>
    public sealed class TestLease : IDisposable
    {
        private readonly SoundControl _owner;
        private readonly CancellationTokenSource _interrupted = new();

        internal TestLease(SoundControl owner)
        {
            _owner = owner;
            Interrupted = _interrupted.Token;
        }

        /// <summary>Cancelled when somebody else needs the device.</summary>
        public CancellationToken Interrupted { get; }
        public string? Reason { get; private set; }

        /// <summary>Returns false if the device was taken away in the meantime.</summary>
        public bool PlayTone(double frequency, double levelDb, double seconds)
        {
            lock (_owner._lock)
            {
                if (_owner._test != this) return false;
                _owner.Pipeline.PlayTone(frequency, levelDb, seconds);
                return true;
            }
        }

        internal void Interrupt(string reason)
        {
            Reason = reason;
            // Runs the reactions on another thread, because the caller may hold the server's lock.
            _ = _interrupted.CancelAsync();
        }

        public void Dispose()
        {
            lock (_owner._lock)
            {
                if (_owner._test != this) return;
                _owner.EndTestLocked();
                _owner.UpdateLocked();
            }
        }
    }

    private PlaybackPipeline Pipeline => pipeline;
}
