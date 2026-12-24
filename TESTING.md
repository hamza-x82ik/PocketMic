# Testing

## Automated tests

| What | Command |
|---|---|
| Windows unit and server tests | `bash scripts/test-windows.sh` |
| Phone core tests | `cd android` then `./gradlew :core:test` |
| Phone screens, drawn on the PC | `./gradlew :ui-preview:test` |
| App on an Android emulator or phone (replaces the stored pairing) | `./gradlew :app:connectedDebugAndroidTest` |
| Update from PocketMic keeps the pairing, signed release starts | Only on GitHub, job *App on an Android 13 emulator (update)* |
| Forgotten old name, or a missing name that protects data | `node tests/branding/check.mjs` |
| Rules that judge the sound of the end-to-end test | `node --test tests/e2e/checks.test.mjs` |
| Did every expected test run, does a private test folder belong together | `node --test tests/tools/*.test.mjs` |
| Rules that judge Microsoft's certification report | `./tests/certification/run.ps1` in PowerShell |
| Both together, over real TCP and TLS | `node tests/e2e/run.mjs` after building `duovaaz-cli` and `:sender-cli:installDist` |

`tests/expected-tests.txt` says how many tests each class has. GitHub compares it with what really ran,
so a test that is skipped or not found fails the build. Whoever adds a test changes the number there.

If Smart App Control blocks the Windows programs on your PC, do not try again and do not switch it
off. GitHub runs these tests.

With the project-local tools, run `. scripts/env.sh` first (Git Bash). All
automated tests use synthetic sound. GitHub Actions runs all of them on each push.

The emulator tests run the real app on Android 13 against a simulated laptop.
They cover the Android Keystore, Android's TLS, the microphone service with the
screen off, mute, reconnection and quick restarts. The emulator's microphone and
network are not real ones.

Some of them replace the microphone by a pretend one that "speaks" numbers and can
be held while it opens. They press the real Mute buttons on the screen and in the
notification, and then look at the numbers that arrive at the simulated laptop.

`NotificationCardTest`, `LockPageTest` and `LockPageWithoutNotificationsTest` lock the emulator with a PIN and tap the buttons on
the lock screen. They replace the PIN of the device, so never run them on a phone in use. The
normal command leaves them out. The GitHub job starts them on their own.

The end-to-end test judges every 50 ms of the tone: level, purity, gaps, silence
while muted and recovery after a fault. The limits are in `tests/e2e/checks.mjs`.
A missing or impossible measurement fails the test. It never counts as silence.
The receiver tests hold two connections at chosen places, so that they meet in the
wrong order every time. The Store job fails if the certification report is missing,
incomplete or contains a failed required check.

`tests/independent` contains the tests of the independent reviewer, exactly as they were delivered.
They run together with ours. `OldButtonsTest` keeps the buttons of an earlier session and presses them
in a newer one.

**The first moments of the sound** have their own measurement, `node tests/e2e/startup.mjs FOLDER`. It
starts the real programs many times and writes down when every step happened. It judges nothing. The
limit for lost sound stays in `checks.mjs`. On GitHub it runs as *Start of the sound* and keeps every
result, also the bad ones. `tests/e2e/startup-compare.sh` lets several commits take turns on the same
machine. Only such a comparison shows whether a change helped, because GitHub's machines differ a lot.

The end-to-end test replaces two things: a tone instead of the microphone and a
measuring sink instead of the sound card. It proves nothing about real Wi-Fi,
Bluetooth, VB-CABLE or phone behaviour.

## Physical checklist

New to this? Follow [docs/PHYSICAL_TESTING.md](docs/PHYSICAL_TESTING.md), which
explains every step. For the new phone screens on a Galaxy A32, see
[docs/INSTALL_A32.md](docs/INSTALL_A32.md) and [docs/A32_CHECKLIST.md](docs/A32_CHECKLIST.md).
The list below is the complete short version.

Write down date, versions, phone, PC and result. Use headphones on the PC.

### First working microphone

- [ ] **Test microphone path** passes with VB-CABLE
- [ ] Pair with the QR code
- [ ] Record 30 seconds from CABLE Output in Sound Recorder and understand every word
- [ ] Repeat with the router's internet cable unplugged
- [ ] Mute and unmute: silence begins at once, no old word after unmuting
- [ ] Lock the phone with Duovaaz open: Mute, Stop and Unlock work, Unlock asks for the PIN or finger
- [ ] Lock it with another app open: the notification opens and has Mute and Stop
- [ ] Tap Start and at once Mute, then speak: nothing is recorded until you unmute
- [ ] Start the phone during **Test microphone path**: the test stops, the phone is heard
- [ ] Use it in one real voice app

### Reliability

| Test | Pass if | Result |
|---|---|---|
| Restart both devices, repeat the next day | Connects without reinstalling or pairing | |
| Router without internet | Clear recording | |
| Phone hotspot | Clear recording | |
| Screen locked for 30 minutes | No disconnect, growing delay or silence | |
| Wi-Fi off for 10 seconds | Back within 15 seconds, no old speech, mute state kept | |
| Stop while reconnecting | No further attempts, microphone icon gone | |
| Wrong code, second phone | Refused with a clear message | |
| *Forget phone* while live | Silent at once, still refused after restarting Duovaaz | |
| Remove or disable CABLE Input | Visible error, nothing on the speakers | |
| Refuse the microphone permission | Clear message, can be repeated | |
| Phone call during use | "Interrupted", continues afterwards | |
| Laptop sleep and wake | Works after pressing Start again | |
| Start and Stop 20 times | Always connects | |

### Bluetooth, with Wi-Fi and mobile data off

- [ ] Pair, connect and record 30 seconds
- [ ] 30 minutes with the screen locked
- [ ] Mute, reconnect after walking away, next day
- [ ] The same with Bluetooth headphones connected

### Delay

Use a separate recorder that hears both a clap and its playback, quietly. Measure
the gap in the waveform ten times. Report the median and the worst value and how
the sound was played back. The first Wi-Fi goal is a median below 150 ms. Buffer
sizes and round-trip times are not end-to-end delay.
