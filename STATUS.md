# Status

Last updated: 24 December 2026, version 0.1.0 (unreleased).

What the words mean:

- **Compiled**: builds without errors.
- **Auto-tested**: covered by automated tests that pass.
- **Simulated**: tested with a synthetic tone or a simulated fault, not real hardware.
- **Physically verified**: seen working on a real phone and PC.

**Nothing has been physically verified yet.**

An independent code review found 13 points. A second review checked the corrections
and found one more privacy fault: Mute was ignored while the phone was still starting.
That is corrected too. Everything is on the branch `fix/codex-audit` and waits for the
next review. `main` does not contain it yet.

The branch `feature/native-ui` builds on that and adds a new interface for both apps, and the new
name **Duovaaz** (formerly PocketMic, see [docs/RENAMING.md](docs/RENAMING.md)). This interface is the
intended Store version if the review confirms it. The branch changes no sound, network or pairing code. The phone app also has a page of its own on the
lock screen and a new card in the notification. Its pictures, tests and open points are in
[UI_REPORT.md](UI_REPORT.md).

An independent audit of `feature/native-ui` at `ab9f324` asked for changes. The corrections are on the branch
`fix/independent-audit`: no sound from the muted time after Unmute, buttons of an old session do nothing,
"Mic off" follows Android, stricter sound rules, less loss at the start, and Unmute stays in one line. They wait for
the auditor's second look. Nothing is merged.

Results from GitHub Actions on 24 December 2026 for commit `c2423db` of `fix/independent-audit`:

| What | Result |
|---|---|
| Windows tests | 131 of 131 pass |
| Phone screens, drawn on a computer | 24 of 24 tests pass |
| Phone core tests | 80 of 80 pass, seven of them are the auditor's own |
| End-to-end: phone code to Windows receiver over TCP and TLS | 6 of 6 scenarios pass, every 50 ms judged (simulated sound). **Can still fail now and then:** 4 of the 28 finished runs up to `65dbc0a` failed, because sound was lost in the first half second. That is rarer now, not gone, see KNOWN_ISSUES.md |
| Start of the sound, one at a time | 0 of 90 starts lost sound (simulated) |
| Start of the sound, six at a time on one machine | Loss in 32 of 720 starts, before the correction 59 of 720. Above the limit: 7, before 22 (simulated) |
| Rules that judge sound and certification | 29 of 29 and 16 of 16 pass |
| Android app | Compiles, lint passes, unsigned release APK built. Debug APKs are no longer offered for download |
| Update from PocketMic to Duovaaz on the emulator | The paired laptop, its key and the settings stay (both builds with the same test key) |
| Signed release app on the emulator | Signed with a throwaway key: starts, updates itself, an update with another key is refused. **The real key does not exist yet** |
| Old name | Not left anywhere by mistake, and every name that protects data is still there |
| App on an Android 13 emulator | 51 of 51 tests pass, and 4 more for the update: mute, stop and unlock on a phone locked with a PIN, unmute only with that PIN, hidden details, pairing, rotation, notifications off, TLS, encrypted storage, microphone, screen off, mute at every moment of the start, reconnection, quick restarts (simulated laptop, for the mute tests also a pretend microphone) |
| Windows app | Starts on a GitHub machine, window opens, port answers. Not tested with a sound device |
| Microsoft Store package | Unsigned, test identity. A test-signed copy installs, starts and uninstalls without leftovers on a GitHub machine. Microsoft's certification kit: all required checks pass, one optional check fails, verdict REVIEW, see docs/STORE.md. **Nothing submitted**, the open points are listed there |
| Known flaws in libraries | None found in the NuGet and OSV databases |

The tag `checkpoint-2026-12-22` marks the first version that passed every automated
test. It is not a release and says nothing about real devices.

On the development laptop, Smart App Control blocks new builds, so the Windows
programs are tested only on GitHub's machines for now.

## Phase 0: environment

- [x] Hardware and tools inspected
- [x] Project-local .NET SDK, JDK, Gradle and GitHub CLI
- [x] Protocol and shared fixtures frozen before coding
- [ ] Local Android SDK (optional, the owner has to accept Google's license)
- [ ] VB-CABLE installed (the owner has to install it)
- [ ] Windows allows the receiver to run (blocked by Smart App Control, see docs/SIGNING.md)
- [x] Public GitHub repository with automated builds

## Phase 1: Windows receiver

- [x] Jitter buffer, resampler, drift correction, gain, limiter: auto-tested, simulated
- [x] Device list and choice, never silently the speakers: compiled
- [x] WASAPI output with recovery: compiled
- [x] Self-test with a synthetic tone: its rules are auto-tested with a pretend device, the Windows part is compiled
- [ ] Tone recorded from CABLE Output: pending

## Phase 2: Android app

- [x] Frame assembly, queue, gain, meter maths: auto-tested
- [x] Capture, foreground service, notification, screen: auto-tested on an emulator
- [x] Debug and unsigned release APK: built by GitHub Actions
- [x] Lock-screen page and notification card: auto-tested on an emulator with a PIN
- [ ] Screen lock on the real phone, calls, permission changes: pending phone

## Phase 3: Wi-Fi

- [x] Receiver protocol, TLS, pairing, one phone at a time: auto-tested
- [x] Phone protocol, pinning, reconnection: auto-tested against a simulated laptop
- [x] End-to-end scenarios (three sample rates, mute, 10 s link loss, receiver restart): simulated
- [ ] 30 seconds of speech recorded offline: pending
- [ ] One real voice app: pending

## Phase 4: reliability

- [x] One simulated hour with 300 ppm clock drift: simulated
- [ ] Every row of the table in TESTING.md: pending

## Phase 5: Bluetooth

- [x] Windows RFCOMM service: compiled. Its stream handling is auto-tested over a simulated radio
- [x] Phone RFCOMM client, paired-device list, 16 kHz mode: compiled
- [ ] First Bluetooth connection: pending
- [ ] 30-minute recording without a router: pending

## Phase 6: packaging

- [x] Windows window and tray icon: starts on a GitHub machine (auto-tested)
- [x] Self-contained Windows build: built by GitHub Actions, unsigned
- [x] Microsoft Store package and texts: prepared, auto-tested, not submitted
- [ ] Signed Windows build: see docs/SIGNING.md
- [x] Way to a signed release APK: auto-tested with a throwaway key, see docs/ANDROID_RELEASES.md
- [ ] Signed release APK: the owner has to create the permanent key

## Next exact action

First the auditor looks at `fix/independent-audit` again. Then the owner
chooses how to run the receiver for the first time: on another PC without Smart App
Control, or through a private Store release (docs/STORE.md).
Then follow docs/PHYSICAL_TESTING.md from part 1.
