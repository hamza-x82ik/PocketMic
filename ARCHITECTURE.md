# Architecture

## Parts

| Folder | Contents |
|---|---|
| `protocol/` | The contract between both programs, and shared test data |
| `android/core` | Protocol, TLS, queue, reconnection. Plain Kotlin, tested without a phone |
| `android/app` | Microphone, foreground service, storage, Bluetooth, screen |
| `android/sender-cli` | Development tool: the phone's network code with a test tone |
| `windows/PocketMic.Core` | Receiver: protocol, pairing, audio, Wi-Fi and Bluetooth |
| `windows/PocketMic.App` | Window and tray icon |
| `windows/PocketMic.Cli` | Console receiver, self-test, test sink |
| `tests/e2e` | Runs phone code against the real receiver |

A good order for reading the code: `protocol/v1.md`, `Framing.kt`,
`MicSession.kt`, `ReceiverServer.cs`, `JitterBuffer.cs`, `PlaybackPipeline.cs`.

## The path of a sound

1. `AudioCapture` reads the microphone on a high-priority thread and builds 10 ms frames.
2. `AudioQueue` holds at most 100 ms. If the network is slow, the oldest frame is dropped.
3. `MicSession` sends frames through TLS.
4. `ReceiverServer` checks each frame and writes it to the `JitterBuffer`.
5. `JitterBuffer` waits for 40 ms (Bluetooth 60 ms), then plays. If it runs dry it
   waits again and keeps a little more. Above its cap it drops the oldest sound.
6. `Resampler` converts to the device's sample rate and corrects clock drift.
7. `PlaybackPipeline` applies volume, limits peaks and measures the level.
8. `AudioOutput` hands it to Windows (WASAPI shared mode).

## Decisions

| Decision | Reason |
|---|---|
| Native Android app | Only a microphone foreground service keeps working with the screen locked |
| VB-CABLE instead of an own driver | A Windows driver is hard to write, sign and keep safe |
| TCP with TLS first, not UDP | Simple and well-tested. Old audio is dropped at both ends, so a stall costs a gap and not a growing delay. To be measured on real Wi-Fi |
| One pinned certificate, no authorities | The two devices know each other. Nobody else has to be trusted |
| Listen on all adapters, accept only private addresses | The roadmap proposed one selected address. That address changes between router and hotspot, and would break the next-day connection |
| Correct clock drift by resampling | Phone and laptop clocks differ slightly. Without correction, a long call slowly gains delay or gaps |
| Never choose another output device automatically | A missing cable must not put your voice on the speakers |
| 16 kHz over Bluetooth by default | 256 kbit/s instead of 768. Enough for speech |
| Same TLS and login over Bluetooth | Bluetooth pairing alone does not prove which program is on the other side |

## Reliability rules

- The phone retries after 1, 2, 4 and 8 seconds, at once when the network returns, and gives up after 60 seconds.
- A phone that reconnects replaces its own old connection.
- Both sides treat 6 seconds of silence on the link as a lost connection.
- The receiver reopens its sound device, network port and Bluetooth service after errors and sleep.
- Stop is final. Nothing starts the microphone except the Start button.
