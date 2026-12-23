# Microsoft Store: findings and preparation

Checked on 23 December 2026. **Nothing has been submitted, registered or paid.**
The texts to copy into the forms are in [STORE_SUBMISSION.md](STORE_SUBMISSION.md).

## Short answer

| Question | Answer |
|---|---|
| Can a person in Pakistan register? | Very probably. Microsoft's [older list of countries][list] names Pakistan (1,959 PKR for a person). Registration is now [free in nearly 200 markets][free], but no current page lists them. One person from Moldova [reported][moldova] that their country was missing, so only the country list in the form is proof. |
| Is a CNIC accepted? | Not confirmed. Microsoft accepts a [passport, driving licence or identity card][verify] and does not name the CNIC. |
| Does VB-CABLE break the rules? | It needs Microsoft's agreement, case by case. At least two similar apps got it in late 2026. |
| Can it be published? | Probably. The old name was taken, the new one is **Duovaaz**. |
| Private testing? | Yes, with a private audience. The certification is the same. |
| Cost? | Nothing: no registration fee, no certificate. |

## What still blocks a submission

| # | Blocker | Who |
|---|---|---|
| 1 | **The name Duovaaz is not reserved yet**, and the trademark check is open | Owner |
| 2 | **No account yet**, so the three identity values for the package are missing | Owner registers |
| 3 | **The testers cannot get the phone app.** Policy 10.3 says the product must be testable, and the description promises a phone app. A download that they can reach is needed, planned as a signed GitHub pre-release, see [ANDROID_RELEASES.md](ANDROID_RELEASES.md) | Owner creates the key and allows the publication |
| 4 | **The driver rule** needs a yes from Microsoft | Microsoft |
| 5 | **Never used on real devices.** Policy 10.1.2 wants a fully functional product. The private release is meant for this test, so every sentence of the listing must stay careful | Owner tests |
| 6 | **The review.** The new interface (`feature/native-ui`) is the intended Store version. An independent review has to confirm it first | Reviewer |

## The driver rule

[Policy 10.2.4][policy] (version 7.20):

1. An app may need other software if its description says so at the beginning.
2. Needing a driver that is not from Microsoft is generally not allowed. Microsoft may
   consider it case by case for **WHCP certified** drivers. The need must be named in the
   certification notes.

What is known about VB-CABLE:

- **WHCP: not confirmed.** Another project [reports][micbridge] that its driver catalog is
  signed by Microsoft. That can also be the simpler *attestation* signature. Only VB-Audio
  can say it. A question to them is in [STORE_SUBMISSION.md](STORE_SUBMISSION.md).
- **Use version 3.5.2.0 or newer.** Older ones have a serious security hole, see below.
- Since April 2026, Windows 11 [trusts by default only drivers from the WHCP programme and
  an allow list][kernel]. If Windows refuses VB-CABLE one day, Duovaaz cannot reach other apps.
- [VB-Audio's terms][vbterms]: free for private use, donation welcome, companies pay.

Apps in the Store that name VB-CABLE as needed: [PocketMic by Kariha Digital][other]
(7 December 2026) and [Phone Input][phoneinput] (16 November 2026). This shows that a yes is
possible. It does not bind Microsoft, and we do not know what those publishers wrote. Other
apps were [refused][refused] with the words "contains drivers that have not been provided by Microsoft".

How Duovaaz stays on the safe side:

- It never contains, downloads or installs the driver.
- It works without it: the user can choose any other sound output.
- It names the need openly, in the description and in the notes.

The button that was called *Install the cable* is now **Open VB-Audio's website**, because that is
all it does. Policy 10.1.5 lets apps offer add-ons, "excluding non-Microsoft drivers", and a tester
could have read the old words as "this app installs a driver".

### The security hole in VB-CABLE

Checked again on 23 December 2026 in the official records: [CVE-2026-124019][cve].

| Question | Answer |
|---|---|
| Affected | **All versions before 3.5.2.0** |
| Corrected | 3.5.2.0 |
| What can happen | A program that already runs on the PC can crash Windows or get full rights. Not possible from the network |
| How serious | High: 7.8 of 10 (CVSS 3.1), 8.5 of 10 (CVSS 4.0) |
| Who says so | The [CVE record][cverecord] by [VulnCheck][vulncheck], published on 16 November 2026, also listed by NVD, whose own analysis is still open |
| What VB-Audio says | Its page offers a new package, Pack46 of November 2026, but does not mention the hole or the driver's version |

That Pack46 contains 3.5.2.0 comes from another project and not from VB-Audio. So users should look
at the version in Device Manager after the installation, as [INSTALL.md](INSTALL.md) explains.

## The name

The first name, PocketMic, is taken by [an app that does the same job][other]. The owner chose
**Duovaaz** and found no obvious app or company with exactly this name. On 23 December 2026 there
was also none in the Microsoft Store, Google Play, Apple's App Store or among GitHub projects.
Only the reservation in Partner Center proves that the name is free there. A formal trademark
check is still open. What changed and what did not is in [RENAMING.md](RENAMING.md).

## Registration

Only the owner can do this, because it needs an identity check and agreeing to terms.

- Start at <https://storedeveloper.microsoft.com> with a personal Microsoft account and choose
  **Individual**. Other entrances still show the old paid way. If a page asks for a card, stop.
- First look for Pakistan in the country list. If it is missing, do not choose another country.
- Prepare the original ID and a phone for the selfie. The name in the account must match the
  ID exactly and in the same script. Take a document with English text. The passport is the safest.
- An individual account cannot become a company account later.
- If it fails, write to the support address shown there. Do not try many times.

## Backup to OneDrive must be off

Partner Center has a box that lets Windows copy an app's data into the user's OneDrive.
[Microsoft ticks it by default][declarations]. It **must be unticked for every submission**, for three reasons:

1. The data contains the PC's identity key and the record of the paired phone.
2. [The privacy policy](PRIVACY.md) promises that the data stays on the PC.
3. A copy would be useless: the key is bound to one Windows account, so another PC cannot read it.

The package itself cannot switch it off. Only this box in the form does, so it is in the last
checklist of [STORE_SUBMISSION.md](STORE_SUBMISSION.md).

## Private testing

- [Private audience][visibility]: only the Microsoft accounts you list can see and install the
  app. Choose it **before the first submission**. After a public release you cannot go back.
- Testers sign in to the Store with that account and open the special link from *App identity*.
  New testers can be added without a new submission. It can take 30 minutes.
- Microsoft signs the package, so Smart App Control should accept it. This is not yet tried.
- Certification takes [up to three business days][cert]. Updates go through it again.

## The package

| Point | State |
|---|---|
| Format, x64, version ending in 0, SHA-256, size | Meets the [requirements][package] |
| Signature | None needed, Microsoft signs it |
| `runFullTrust` | Needed for every ordinary desktop program. Must be explained in the form |
| `microphone` | Used only by the test of the microphone path |
| Firewall | TCP and UDP 8765, private networks only |
| Screen scale | **Changed on 23 December:** now also declared in the program file. Microsoft's kit no longer warns about it |
| Uninstall | **New test, passes:** settings and identity disappear with the app |
| Name | Duovaaz. The build script refuses the old name and files that still have it |
| Identity | Test values until the account exists |

`scripts/build-msix.ps1` builds the unsigned package and uploads nothing.
`scripts/test-msix.ps1` installs, starts, photographs and removes it on a GitHub machine and
runs Microsoft's *Windows App Certification Kit*. On 23 December 2026 **all required checks
passed without a warning**. One optional check fails (*Blocked executables*), because parts of
the .NET runtime can start other programs. Our verdict therefore stays REVIEW. Passing this kit does not mean that Microsoft will approve the app.

[list]: http://web.archive.org/web/20240530232840/https://learn.microsoft.com/en-us/windows/apps/publish/partner-center/account-types-locations-and-fees
[free]: https://blogs.windows.com/windowsdeveloper/2025/09/10/free-developer-registration-for-individual-developers-on-microsoft-store/
[verify]: https://learn.microsoft.com/en-us/partner-center/enroll/complete-identity-verification
[policy]: https://learn.microsoft.com/en-us/windows/apps/publish/store-policies
[other]: https://apps.microsoft.com/detail/9P660J3VWXGS
[phoneinput]: https://apps.microsoft.com/detail/9P9P5HVNBCF3
[refused]: https://learn.microsoft.com/en-us/answers/questions/2116681/
[micbridge]: https://github.com/iAbadia/micbridge/blob/main/native/vb-cable/README.md
[cve]: https://nvd.nist.gov/vuln/detail/CVE-2026-124019
[declarations]: https://learn.microsoft.com/en-us/windows/apps/publish/publish-your-app/msix/product-declarations
[cverecord]: https://www.cve.org/CVERecord?id=CVE-2026-124019
[vulncheck]: https://www.vulncheck.com/advisories/vb-audio-vb-cable-kernel-driver-out-of-bounds-write
[kernel]: https://techcommunity.microsoft.com/blog/windows-itpro-blog/advancing-windows-driver-security-removing-trust-for-the-cross-signed-driver-program/4504818
[vbterms]: https://vb-audio.com/Services/licensing.htm
[visibility]: https://learn.microsoft.com/en-us/windows/apps/publish/publish-your-app/msix/visibility-options
[cert]: https://learn.microsoft.com/en-us/windows/apps/publish/publish-your-app/msix/app-certification-process
[package]: https://learn.microsoft.com/en-us/windows/apps/publish/publish-your-app/msix/app-package-requirements
