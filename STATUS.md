# Status

Last updated: 22 December 2026, version 0.1.0 (unreleased).

What the words mean:

- **Compiled**: builds without errors.
- **Auto-tested**: covered by automated tests that pass.
- **Simulated**: tested with a synthetic tone or a simulated fault, not real hardware.
- **Physically verified**: seen working on a real phone and PC.

**Nothing has been physically verified yet.**

Results from GitHub Actions on 22 December 2026:

| What | Result |
|---|---|
| Windows tests | 61 of 61 pass |
| Phone core tests | 26 of 26 pass |
| End-to-end: phone code to Windows receiver over TCP and TLS | 6 of 6 scenarios pass (simulated sound) |
| Android app | Compiles, lint passes, debug APK built |
| App on an Android 13 emulator | All tests pass: pairing, TLS, encrypted storage, microphone, screen off, mute, reconnection, quick restarts (simulated laptop) |
| Windows app | Starts on a GitHub machine, window opens, port answers. Not tested with a sound device |
| Microsoft Store package | Unsigned, test identity. A test-signed copy installs, starts and uninstalls on a GitHub machine. Microsoft's certification kit: warning, see docs/STORE.md. **Nothing submitted** |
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
- [x] Self-test with a synthetic tone: compiled
- [ ] Tone recorded from CABLE Output: pending

## Phase 2: Android app

- [x] Frame assembly, queue, gain, meter maths: auto-tested
- [x] Capture, foreground service, notification, screen: auto-tested on an emulator
- [x] Debug APK: built by GitHub Actions
- [ ] Screen lock, calls, permission changes: pending phone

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
- [ ] Signed release APK: needs a key owned by the owner

## Next exact action

The owner chooses how to run the receiver for the first time: on another PC without
Smart App Control, or through a private Store release (docs/STORE.md), which needs a
new name. Then follow docs/PHYSICAL_TESTING.md from part 1.
