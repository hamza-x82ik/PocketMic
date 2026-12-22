# Known issues

- **Smart App Control blocks unsigned builds.** See [docs/SIGNING.md](docs/SIGNING.md).
- **Nothing has been tested on physical devices yet.** See [STATUS.md](STATUS.md).
- After 60 seconds without a link, for example after the laptop slept, the phone
  releases the microphone. Press Start again. This is intended.
- Windows Firewall blocks the phone on networks marked *Public* until you allow it.
- Networks that isolate clients cannot work. Use a hotspot or Bluetooth.
- TCP can pause on bad Wi-Fi. The pause becomes a short gap.
- Only one phone can be paired at a time.
- Android 17 adds a local network permission for apps that target it. PocketMic
  targets Android 16, so this is a task for later.

## For developers

- Java cannot open its internal sockets when the temp folder uses a shortened
  name (`C:\Users\NAME~1`). Gradle then fails with "Unable to establish loopback
  connection". `scripts/env.sh` works around it.
