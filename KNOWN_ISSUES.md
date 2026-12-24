# Known issues

- **Smart App Control blocks unsigned builds.** See [docs/SIGNING.md](docs/SIGNING.md).
- **Nothing has been tested on physical devices yet.** See [STATUS.md](STATUS.md).
- **VB-CABLE before version 3.5.2.0 has a security hole** ([CVE-2026-124019](https://nvd.nist.gov/vuln/detail/CVE-2026-124019)).
  Duovaaz does not check the version. See [docs/STORE.md](docs/STORE.md).
- From 2027, Android will ask more of apps from outside Google Play. See
  [docs/ANDROID_RELEASES.md](docs/ANDROID_RELEASES.md).
- Right after "Live", a few hundredths of a second can be missing when the phone or the network is very
  busy, because the phone keeps at most 0.1 seconds of unsent sound. In measurements with six
  starts at the same time on one overloaded machine, about 4 of 100 starts lost something, at most
  0.2 seconds. A start alone never lost anything. For the same reason, the automatic end-to-end test,
  which also starts six at once, can still fail now and then. Not yet measured on a real phone.
- After 60 seconds without a link, for example after the laptop slept, the phone
  releases the microphone. Press Start again. This is intended.
- Windows Firewall blocks the phone on networks marked *Public* until you allow it.
- Networks that isolate clients cannot work. Use a hotspot or Bluetooth.
- Mute silences everything that Duovaaz still holds. Sound that Windows or the
  sound device already took over, a few hundredths of a second, still plays.
- TCP can pause on bad Wi-Fi. The pause becomes a short gap.
- The first test APKs were signed with a new throwaway key each time. Android refuses to install
  a version with another key. docs/INSTALL_A32.md says which ones fit together. Uninstalling
  deletes the pairing. Releases with the permanent key will not have this problem.
- After Unmute, the first moment of your voice can be missing: the phone waits until it can prove that
  the sound is new. In simulations this was about 0.02 to 0.06 seconds, and up to 0.14 on a phone that does not
  tell how old its sound is. Not yet measured on a real phone.
- Before "Live" appears, nothing you say is sent, and the app does not count it as lost.
- The page on the lock screen opens when Duovaaz is on the screen while the phone is locked. If Android
  closes Duovaaz's screen before the display turns off, the page does not appear, on purpose, because
  the user may have left the app. Mute and Stop are then on the notification.
- If the PC loses its sound output, the phone still says "Live". Only the PC shows the problem.
- Only one phone can be paired at a time.
- Android 17 adds a local network permission for apps that target it. Duovaaz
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
