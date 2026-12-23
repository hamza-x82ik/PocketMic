# Architecture

## Parts

| Folder | Contents |
|---|---|
| `protocol/` | The contract between both programs, and shared test data |
| `android/core` | Protocol, TLS, queue, reconnection. Plain Kotlin, tested without a phone |
| `android/app` | Microphone, foreground service, storage, Bluetooth, screen |
| `android/sender-cli` | Development tool: the phone's network code with a test tone |
| `android/apk-sign` | Tool for the owner: signs a release with the permanent key. Not part of the app |
| `windows/PocketMic.Core` | Receiver: protocol, pairing, audio, Wi-Fi and Bluetooth |
| `windows/PocketMic.App` | Window and tray icon. The folder `Ui` only draws and reports clicks, `MainForm` connects it with the receiver |
| `windows/PocketMic.Preview` | Saves pictures of the window with sample values. Not part of the app |
| `android/ui-preview` | The same for the phone screens, and a clickable demo on the PC. Not part of the app |
| `windows/PocketMic.Cli` | Console receiver, self-test, test sink |
| `tests/e2e` | Runs phone code against the real receiver |

The project was called PocketMic before December 2026. Folders, namespaces and stored data keep
that name on purpose, see [docs/RENAMING.md](docs/RENAMING.md).

A good order for reading the code: `protocol/v1.md`, `Framing.kt`,
`MicSession.kt`, `ReceiverServer.cs`, `SoundControl.cs`, `JitterBuffer.cs`, `PlaybackPipeline.cs`.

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
| Recognise the cable by its adapter, not its name | The user can rename a device in Windows. Both sides of one cable share the adapter |
| One data folder, one running receiver | Otherwise the console program could forget a phone that the open window still lets in |
| 16 kHz over Bluetooth by default | 256 kbit/s instead of 768. Enough for speech |
| Same TLS and login over Bluetooth | Bluetooth pairing alone does not prove which program is on the other side |

## Reliability rules

- The phone retries after 1, 2, 4 and 8 seconds, at once when the network returns, and gives up after 60 seconds.
  The 60 seconds are one fixed end time. A slow attempt cannot extend it.
- A phone that reconnects replaces its own old connection. Owning the connection and
  owning the sound change in one step, so the old one cannot disturb the new one.
- Only `SoundControl` switches the sound device on and off. The test tone runs only
  while no phone is connected, and a phone that connects ends the test.
- After a mute the next block for the sound device is silent. The queue, the soft
  fade and the resampler all forget the old sound.
- A pairing or setting counts only after it is on the disk. *Forget phone* is the
  other way round: it counts at once, and the window says so if the disk refuses.
- Both sides treat 6 seconds of silence on the link as a lost connection.
- The receiver reopens its sound device, network port and Bluetooth service after errors and sleep.
- Mute counts from the moment Start is pressed, also while the microphone is still
  opening. The phone has one mute value. The screen, the notification, the first HELLO
  and the session follow it. It ends with the session, so every Start begins unmuted.
- Every press of Start owns its microphone and its reports. A late report of an earlier
  one is ignored, and the next microphone opens only after the last one is released.
- Stop is final. Nothing starts the microphone except the Start button.
