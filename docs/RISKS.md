# Risk review

Self-review on 22 December 2026. An independent review by another AI tool followed,
and its findings were corrected on 23 December 2026. A second review confirmed most
corrections and found one more fault, a mute that was ignored while starting. That last
correction has not been reviewed independently yet. This is not a professional security audit.

## Fixed in this review

- **Settings after a power cut.** A file could be replaced before its content was
  safely on the disk. The pairing could then be lost. The content is now written to
  the disk first. A short lock, for example by a virus scanner, no longer fails the
  save (tested).
- **No sound after a very quick reconnect.** Two connections reporting at the same
  moment could leave the output switched off. The later review
  found a second race of this kind. One class now owns the device, and both orders
  are tested.
- **Forget phone.** It could fail when the file was in use, and a phone that was just
  connecting could still get in. Both are fixed and tested.
- **Old speech after mute.** Up to some hundredths of a second could still be heard.
  The next block is now silent (tested without a real sound device).
- **Mute while starting.** The phone ignored it until the microphone was open, and then
  sent sound. A second review found this. Fixed and tested with the real buttons and a
  pretend microphone.
- **The phone's 60-second limit.** Slow attempts could extend it. It is now absolute.

## Security

| Risk | State |
|---|---|
| Someone listens on the network | TLS, and the phone accepts only the paired laptop's certificate. Tested. |
| A stranger connects | Needs an open pairing window and a token or code, five attempts. Tested. |
| Someone copies the PC's settings files | The phone's key is stored only as a hash. The laptop's key is bound to the Windows account. |
| A device on the same network disturbs Duovaaz | Possible: it can occupy the four connection places for some seconds or use up the pairing attempts. It cannot hear anything. Accepted for a home network. |
| A program running as the same Windows user | Can read CABLE Output like any voice app. Cannot be prevented by Duovaaz. |
| Somebody else gets the Android signing key | They could offer a false update. Only the owner has the key, outside the repository and GitHub. See [ANDROID_RELEASES.md](ANDROID_RELEASES.md). |
| Unsigned downloads can be swapped | Open until builds are signed. Take builds only from this repository. |
| Known flaws in libraries | None found in the NuGet and OSV databases on 22 December 2026. Must be repeated before a release. |
| VB-CABLE | A closed-source driver from another company. Duovaaz cannot check it. All versions before 3.5.2.0 let any program on the PC take over Windows ([CVE-2026-124019](https://nvd.nist.gov/vuln/detail/CVE-2026-124019)). The guides ask for a newer one. The app does not check the version. |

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
