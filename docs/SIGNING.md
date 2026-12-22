# Code signing and Smart App Control

Checked on 22 December 2026.

## The problem

Windows 11 Smart App Control (SAC) lets a program file run if Microsoft's cloud
service already trusts it, or if it has a valid signature from a publicly
trusted certificate. Freshly compiled PocketMic files have neither, so SAC
blocks them ("we can't confirm who published pocketmic-cli.dll").

What was found on the development laptop, in the event log
`Microsoft-Windows-CodeIntegrity/Operational`:

- SAC is on and enforcing. Its policy is named `VerifiedAndReputableDesktop`.
- Blocked (event 3077): `pocketmic-cli.dll`, and once each `PocketMic.Core.dll`
  and `PocketMic.Tests.dll` from a debug build.
- The files are not malware and were not downloaded. They were compiled from this
  repository minutes earlier and have no signature.
- The verdict is per file and can change. Test files that were blocked at first
  ran later. That is not something to rely on.
- NAudio and QRCoder libraries are unsigned too, so they could also be blocked.

Microsoft says there is [no way to exempt a single app][faq]. A self-signed
certificate does not help, because it is not publicly trusted.

## Options

| Option | Cost | Keeps SAC on | Notes |
|---|---|---|---|
| Microsoft Store, private audience first | Free | Yes | Microsoft signs Store packages. **Not certain:** policy 10.2.4 restricts apps that need other companies' drivers, and the name PocketMic is taken. Details in [STORE.md](STORE.md). |
| SignPath Foundation | Free | Yes | For open source projects. PocketMic does not qualify yet, see below. |
| Certum *Open Source Code Signing* | [About 49 EUR][certum], cloud version | Yes, if SAC trusts it | Made for individual open source developers. Not confirmed: whether an ID from Pakistan is accepted. |
| Microsoft Artifact Signing | About 10 USD a month | Yes | **Not available:** [individuals only in the USA and Canada][options]. |
| Other bought certificate | [150 to 300 USD a year][options] | Yes | Needs a hardware token or a cloud key. |
| Test on another PC without SAC, for example Windows 10 | Free | Yes | Changes nothing on this laptop. Good for first tests, not a solution for daily use. |
| Turn SAC off | Free | No | Rejected by the owner. |

**Recommendation:** first test on another PC, if one is available. For the laptop
itself, prepare a private Store release. Keep SignPath for the time after a first
public release. Buy nothing before the app has worked on real devices.

Tests do not need to wait for this: GitHub's Windows machines build and run them.

## SignPath Foundation: does PocketMic qualify?

Based on the [published conditions][terms]. SignPath decides, not us.

| Condition | PocketMic |
|---|---|
| OSI-approved license, no dual licensing | Yes, MIT |
| No proprietary components | Yes. VB-CABLE is separate and not distributed. The conditions contain no rule about needing a driver, but SignPath should be told openly |
| No malware, no hacking tools | Yes |
| Built from source in a verifiable way | Yes, GitHub Actions |
| Maintainers sign only their own binaries | Yes, but unsigned NAudio and QRCoder files may only be *included*, not signed. Whether a single-file program that contains them is acceptable must be asked |
| Uninstall instructions | Yes, docs/INSTALL.md |
| Actively maintained | New project, no history yet |
| **Already released in the form to be signed** | **No. There is no release yet** |
| Functionality described on the download page | Partly, README |
| Multi-factor authentication for GitHub and SignPath | Owner must confirm |
| Code signing policy on the home page | Not yet. To be added when applying |
| Project reputation check | Uncertain for a new project |

**Conclusion:** the license and content fit, but PocketMic does not qualify today
because nothing has been released. A sensible order is: verify the app, publish an
unsigned release, then apply. The certificate names *SignPath Foundation* as the
publisher, and every release needs a manual approval.

Nothing has been submitted or bought. Applying needs the owner's decision.

## The phone app

Android accepts an update only if it has the same key as the installed app, so
releases need one permanent key. It is free and self-made. The owner creates it
once and types the password. Nobody else, including an AI assistant, should see it.

1. Create the key outside the repository and keep a backup. If it is lost, users
   have to uninstall the app before they can install a newer one.

   ```powershell
   keytool -genkeypair -keystore "$HOME\pocketmic-release.jks" -alias pocketmic -keyalg EC -groupname secp256r1 -validity 10000 -dname "CN=PocketMic"
   ```

2. Create `android/signing.properties`. Git ignores this file. Use `/` in the path.

   ```
   storeFile=C:/Users/YOUR_NAME/pocketmic-release.jks
   storePassword=...
   keyAlias=pocketmic
   keyPassword=...
   ```

3. Build with `./gradlew :app:assembleRelease`. The signed APK is in
   `android/app/build/outputs/apk/release`.

[faq]: https://support.microsoft.com/en-us/windows/security/threat-malware-protection/smart-app-control-frequently-asked-questions
[certum]: https://shop.certum.eu/open-source-code-signing.html
[options]: https://learn.microsoft.com/en-us/windows/apps/package-and-deploy/code-signing-options
[terms]: https://signpath.org/terms.html
