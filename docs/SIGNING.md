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
| Microsoft Store (individual developer) | Free | Yes | Microsoft signs Store packages. Needs an MSIX package, certification, and [identity verification with a government ID and a selfie][store]. |
| SignPath Foundation | Free | Yes | For open source projects. See below. |
| Microsoft Artifact Signing or a bought certificate | Paid | Yes | Artifact Signing is [Microsoft's preferred way][sign]. |
| Turn SAC off | Free | No | Rejected by the owner. |

Tests do not need to wait for this: GitHub's Windows machines build and run them.

## SignPath Foundation: does PocketMic qualify?

Based on the [published conditions][terms]. SignPath decides, not us.

| Condition | PocketMic |
|---|---|
| OSI-approved license, no dual licensing | Yes, MIT |
| No proprietary components | Yes. VB-CABLE is separate and not distributed |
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

[faq]: https://support.microsoft.com/en-us/windows/security/threat-malware-protection/smart-app-control-frequently-asked-questions
[store]: https://learn.microsoft.com/en-us/windows/apps/publish/partner-center/open-a-developer-account
[sign]: https://learn.microsoft.com/en-us/windows/apps/develop/smart-app-control/code-signing-for-smart-app-control
[terms]: https://signpath.org/terms.html
