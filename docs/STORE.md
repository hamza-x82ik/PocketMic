# Microsoft Store: findings and preparation

Checked on 23 December 2026. **Nothing has been submitted, registered or paid.**
The texts to copy into the forms are in [STORE_SUBMISSION.md](STORE_SUBMISSION.md).

## Short answer

| Question | Answer |
|---|---|
| Can a person in Pakistan register? | Very probably. Microsoft's [older list of countries][list] names Pakistan (1,959 PKR for a person). Registration is now [free in nearly 200 markets][free], but no current page lists them. One person from Moldova [reported][moldova] that their country was missing, so only the country list in the form is proof. |
| Is a CNIC accepted? | Not confirmed. Microsoft accepts a [passport, driving licence or identity card][verify] and does not name the CNIC. |
| Does VB-CABLE break the rules? | It needs Microsoft's agreement, case by case. At least two similar apps got it in late 2026. |
| Can it be published? | Probably, but **not under the name PocketMic**. |
| Private testing? | Yes, with a private audience. The certification is the same. |
| Cost? | Nothing: no registration fee, no certificate. |

## What still blocks a submission

| # | Blocker | Who |
|---|---|---|
| 1 | **The name is taken.** See below | Owner chooses, then the texts in both apps and the listing change |
| 2 | **No account yet**, so the three identity values for the package are missing | Owner registers |
| 3 | **The testers cannot get the phone app.** Policy 10.3 says the product must be testable, and the description promises a phone app. A download that they can reach is needed, for example a GitHub pre-release with the APK | Owner allows the publication |
| 4 | **The driver rule** needs a yes from Microsoft | Microsoft |
| 5 | **Never used on real devices.** Policy 10.1.2 wants a fully functional product. The private release is meant for this test, so every sentence of the listing must stay careful | Owner tests |
| 6 | **The first screen** sounds as if the app installs a driver. See below | Owner allows new words |
| 7 | **Two versions.** The package here is built from `feature/native-ui` (new interface). The audited `fix/codex-audit` has the old one | Owner and reviewer decide which one goes to the Store |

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
- **Use version 3.5.2.0 (Pack46) or newer.** Older ones have a serious security hole:
  any program on the PC can take over Windows ([CVE-2026-124019][cve]).
- Since April 2026, Windows 11 [trusts by default only drivers from the WHCP programme and
  an allow list][kernel]. If Windows refuses VB-CABLE one day, PocketMic cannot reach other apps.
- [VB-Audio's terms][vbterms]: free for private use, donation welcome, companies pay.

Apps in the Store that name VB-CABLE as needed: [PocketMic by Kariha Digital][other]
(7 December 2026) and [Phone Input][phoneinput] (16 November 2026). This shows that a yes is
possible. It does not bind Microsoft, and we do not know what those publishers wrote. Other
apps were [refused][refused] with the words "contains drivers that have not been provided by Microsoft".

How PocketMic stays on the safe side:

- It never contains, downloads or installs the driver.
- It works without it: the user can choose any other sound output.
- It names the need openly, in the description and in the notes.

**One wording should change before a submission.** On a PC without the driver, the first screen
says "Windows needs a virtual cable" and its main button is called **Install the cable**. The
button only opens VB-Audio's website, but a tester may read it as "this app installs a driver".
Policy 10.1.5 lets apps offer add-ons, "excluding non-Microsoft drivers". Suggestion: make
**Choose an output** the main button and call the other one **Open VB-Audio's website**. This
changes the approved design, so the owner decides.

## The name

[PocketMic by Kariha Digital][other] does the same job and is not related to this project. The
name is also used on Google Play and in Apple's App Store. Policy 10.1.1 wants a unique name.

Fifteen possible names were compared on 23 December 2026 with the Microsoft Store, Google
Play, Apple's App Store, GitHub, web addresses and a web search. **No app with these names was
found in the three stores.** Only the reservation in Partner Center proves that a name is free,
and this is not a trademark search.

| Name | Idea | .com / .app | Note |
|---|---|---|---|
| **Lapelink** | lapel microphone + link | free / free | Suggestion: short, fits, nothing found at all |
| Strollmic | walk around while you speak | free / free | Nothing found |
| Voicebarge | carries the voice across | free / free | Nothing found |
| Voicepier | where the voice arrives | free / free | *Voicepie* is a translation app |
| Vozlet | Spanish *voz*, voice | free / free | Vozly and Vozzle are voice apps |
| AirLapel | lapel microphone through the air | free / free | Descriptive, so harder to protect |
| Roammic | roam with a microphone | free / free | Two m in a row, easy to misspell |
| PalmMic | microphone in your palm | free / free | Same pattern as PocketMic |
| Handmic | microphone in your hand | free / free | Two small GitHub projects, very general |
| AwaazLink | Urdu *awaaz*, voice | free / free | A GitHub project has this name |
| Micarry | mic + carry | taken / free | Nothing found besides the address |
| Voxcourier | Latin *vox*, voice | taken / free | Nothing found besides the address |
| Vocarry | voice + carry | taken / free | Nothing found besides the address |
| Bolmic | Urdu *bol*, speak | taken / free | Nothing found besides the address |
| Murmic | murmur + mic | taken / free | Many apps are called Murmur |

A new name changes: the window title, the tray and messages on Windows, the name and texts of
the phone app, both guides, the listing and the privacy policy. The protocol, the data folder and the
phone app's internal ID (`applicationId`) can stay, so nothing technical breaks.

## Registration

Only the owner can do this, because it needs an identity check and agreeing to terms.

- Start at <https://storedeveloper.microsoft.com> with a personal Microsoft account and choose
  **Individual**. Other entrances still show the old paid way. If a page asks for a card, stop.
- First look for Pakistan in the country list. If it is missing, do not choose another country.
- Prepare the original ID and a phone for the selfie. The name in the account must match the
  ID exactly and in the same script. Take a document with English text. The passport is the safest.
- An individual account cannot become a company account later.
- If it fails, write to the support address shown there. Do not try many times.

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
| Real name | **New:** the build script refuses a real package named PocketMic |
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
[kernel]: https://techcommunity.microsoft.com/blog/windows-itpro-blog/advancing-windows-driver-security-removing-trust-for-the-cross-signed-driver-program/4504818
[vbterms]: https://vb-audio.com/Services/licensing.htm
[visibility]: https://learn.microsoft.com/en-us/windows/apps/publish/publish-your-app/msix/visibility-options
[cert]: https://learn.microsoft.com/en-us/windows/apps/publish/publish-your-app/msix/app-certification-process
[package]: https://learn.microsoft.com/en-us/windows/apps/publish/publish-your-app/msix/app-package-requirements
