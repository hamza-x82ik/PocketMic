# Known issues

- **Smart App Control blocks unsigned builds.** See [docs/SIGNING.md](docs/SIGNING.md).
- **Nothing has been tested on physical devices yet.** See [STATUS.md](STATUS.md).
- **The name PocketMic is already used** by another app in the Microsoft Store. A
  Store version needs a new name. See [docs/STORE.md](docs/STORE.md).
- After 60 seconds without a link, for example after the laptop slept, the phone
  releases the microphone. Press Start again. This is intended.
- Windows Firewall blocks the phone on networks marked *Public* until you allow it.
- Networks that isolate clients cannot work. Use a hotspot or Bluetooth.
- Mute silences everything that PocketMic still holds. Sound that Windows or the
  sound device already took over, a few hundredths of a second, still plays.
- TCP can pause on bad Wi-Fi. The pause becomes a short gap.
- Test APKs from GitHub Actions are signed with a new throwaway key each time.
  Android refuses to install one over another: uninstall the old one first and
  pair again. A release APK with a permanent key will not have this problem.
- Only one phone can be paired at a time.
- Android 17 adds a local network permission for apps that target it. PocketMic
  targets Android 16, so this is a task for later.

## For developers

- The clock correction shifts the pitch by up to 0.5 % for some seconds after a
  burst of network data. Tests must measure the tone at the corrected pitch.
- A test tone must not fit a whole number of times into one 10 ms frame. With
  1,000 Hz a lost frame cannot be heard or measured. The tests use 1,020 Hz.
- Smart App Control stops unsigned programs from starting. The Bluetooth test is
  different: it needs a Windows network listener, which some restricted accounts
  may not open. Neither says anything about the code. GitHub runs both.

- Java cannot open its internal sockets when the temp folder uses a shortened
  name (`C:\Users\NAME~1`). Gradle then fails with "Unable to establish loopback
  connection". `scripts/env.sh` works around it.
