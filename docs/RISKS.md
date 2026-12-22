# Risk review

Reviewed on 22 December 2026 by reading the code and running the automated tests.
This is a self-review, not an independent security audit.

## Fixed in this review

- **Settings after a power cut.** A file could be replaced before its content was
  safely on the disk. The pairing could then be lost. The content is now written to
  the disk first. A short lock, for example by a virus scanner, no longer fails the
  save (tested).
- **No sound after a very quick reconnect.** Two connections reporting at the same
  moment could leave the output switched off. The order is now protected. This race
  was found by reading and has no test of its own.

## Security

| Risk | State |
|---|---|
| Someone listens on the network | TLS, and the phone accepts only the paired laptop's certificate. Tested. |
| A stranger connects | Needs an open pairing window and a token or code, five attempts. Tested. |
| Someone copies the PC's settings files | The phone's key is stored only as a hash. The laptop's key is bound to the Windows account. |
| A device on the same network disturbs PocketMic | Possible: it can occupy the four connection places for some seconds or use up the pairing attempts. It cannot hear anything. Accepted for a home network. |
| A program running as the same Windows user | Can read CABLE Output like any voice app. Cannot be prevented by PocketMic. |
| Unsigned downloads can be swapped | Open until builds are signed. Take builds only from this repository. |
| Known flaws in libraries | None found in the NuGet and OSV databases on 22 December 2026. Must be repeated before a release. |
| VB-CABLE | A closed-source driver from another company. PocketMic cannot check it. |

## Reliability

| Risk | State |
|---|---|
| **Nothing was tested on real devices** | The largest risk. Emulators have no real radio, microphone or Samsung battery management. See [PHYSICAL_TESTING.md](PHYSICAL_TESTING.md). |
| Samsung stops the app with the screen off | Foreground service, wake lock and a battery hint exist. Unknown until tested. |
| The laptop's address changes overnight | The phone searches for the laptop. Tested only on one machine. |
| Bluetooth | The code never used a real radio. Expect problems here first. |
| Real Wi-Fi is worse than the tests | Buffer and link loss are simulated only. |
| Sound drivers misbehave after sleep | The output is opened again if it stalls. Not tested with a real device. |
| Smart App Control blocks an update | Any new unsigned file can be blocked, even if an older one ran. Only a trusted signature solves this. |
