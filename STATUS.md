# Status

Last updated: 22 December 2026, version 0.1.0 (unreleased).

What the words mean:

- **Compiled**: builds without errors.
- **Auto-tested**: covered by automated tests that pass.
- **Simulated**: tested with a synthetic tone or a simulated fault, not real hardware.
- **Physically verified**: seen working on a real phone and PC.

**Nothing has been physically verified yet.**

All 55 Windows tests passed locally on 22 December 2026. Later that day the
resampler was made faster and three bugs were fixed. Protocol, security and server
tests passed again after the fixes, and the audio tests passed one by one. The
faster resampler itself is **compiled but untested**, because Smart App Control
now blocks new test builds on the development laptop. GitHub Actions has to run them.

All 23 tests of the phone core pass (22 December 2026).

## Phase 0: environment

- [x] Hardware and tools inspected
- [x] Project-local .NET SDK, JDK, Gradle and GitHub CLI
- [x] Protocol and shared fixtures frozen before coding
- [ ] Android SDK (the owner has to accept Google's license)
- [ ] VB-CABLE installed (the owner has to install it)
- [ ] Windows allows the receiver to run (blocked by Smart App Control, see docs/SIGNING.md)
- [ ] Public GitHub repository (the owner has to sign in)

## Phase 1: Windows receiver

- [x] Jitter buffer, resampler, drift correction, gain, limiter: auto-tested, simulated
- [x] Device list and choice, never silently the speakers: compiled
- [x] WASAPI output with recovery: compiled
- [x] Self-test with a synthetic tone: compiled
- [ ] Tone recorded from CABLE Output: pending

## Phase 2: Android app

- [x] Frame assembly, queue, gain, meter maths: auto-tested
- [x] Capture, foreground service, permissions, notification, screen: written, **not compiled yet**
- [ ] Debug APK: pending Android SDK or GitHub Actions
- [ ] Screen lock, calls, permission changes: pending phone

## Phase 3: Wi-Fi

- [x] Receiver protocol, TLS, pairing, one phone at a time: auto-tested
- [x] Phone protocol, pinning, reconnection: auto-tested against a simulated laptop
- [x] End-to-end scenarios: written, pending a machine that may run the receiver
- [ ] 30 seconds of speech recorded offline: pending
- [ ] One real voice app: pending

## Phase 4: reliability

- [x] One simulated hour with 300 ppm clock drift: simulated
- [ ] Every row of the table in TESTING.md: pending

## Phase 5: Bluetooth

- [x] Windows RFCOMM service: compiled
- [x] Phone RFCOMM client, paired-device list, 16 kHz mode: written, not compiled yet
- [ ] First Bluetooth connection: pending
- [ ] 30-minute recording without a router: pending

## Phase 6: packaging

- [x] Windows window and tray icon: compiled
- [ ] Self-contained Windows build
- [ ] Signed Windows build: see docs/SIGNING.md
- [ ] Signed release APK: needs a key owned by the owner

## Next exact action

Push to GitHub. GitHub Actions then compiles the Android app for the first time
and runs the Windows and end-to-end tests. Fix what fails, then do the physical
checklist in TESTING.md.
