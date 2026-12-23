# Microsoft Store: findings and preparation

Checked on 22 December 2026. **Nothing has been submitted, registered or paid.**

## Short answer

| Question | Answer |
|---|---|
| Can a person in Pakistan register? | Very probably. Microsoft says individual registration works in [nearly 200 markets][free] and that ID checks are supported in all of them. No official page names Pakistan for registration. |
| Is a CNIC accepted? | Not confirmed. Microsoft asks for a valid government ID such as a [passport, driving licence or identity card][verify]. It does not name the CNIC. |
| Does VB-CABLE break the rules? | It needs Microsoft's agreement. Policy [10.2.4][policy] normally forbids depending on other companies' drivers. In practice a [very similar app][other] was accepted in December 2026. |
| Can PocketMic be published? | Possible, not certain, and **not under the name PocketMic**, which is taken. |
| Private testing? | Yes, with a private audience. It still goes through certification. |
| Cost? | No registration fee, no certificate. |

## The driver rule

Policy 10.2.4 has two parts:

1. An app may need other software if its description says so at the beginning.
2. Depending on drivers that are not from Microsoft is generally not allowed. It
   can be considered case by case for drivers with Microsoft's hardware
   certification (WHCP), and must be named in the certification notes.

VB-CABLE is such a driver. Whether it has WHCP certification is **not confirmed**.

One useful precedent: a [Store app by Kariha Digital][other], published on
7 December 2026, turns a phone into a Windows microphone and says in its first
lines that VB-CABLE must be installed. Another reviewer can still decide
differently, and we do not know what that publisher told Microsoft.

What we do: name the dependency openly, never bundle or install the driver, and
let the app work with any output device.

## The name is taken

That app is also called **PocketMic**. It is not related to this project. Policy
10.1.1 requires a unique name, so the Store version needs another one. Using a new
name for the whole project would avoid confusion. The owner decides.

## Registration

Only the owner can do this, because it needs an identity check and agreeing to terms.

- Start at <https://storedeveloper.microsoft.com> with a personal Microsoft account
  and choose **Individual**. It cannot be changed to a company account later.
- Prepare the original ID, a phone camera for the selfie, and two-step sign-in.
- The name in the account must match the ID exactly and in the same script. A
  card with English text is the safer choice, and a passport is the fallback.
- If the page asks for a card payment, stop. The new registration is free.
- If it fails, write to the support address shown there. Do not try many times.

## Private testing

- [Private audience][visibility]: only Microsoft accounts you list can see and
  install the app. Choose it **before the first submission**. After a public
  release you cannot go back.
- Package flights need an app that is already published.
- Both use Microsoft's signature, so Smart App Control should accept the app.
- Certification takes [up to three business days][cert].

## Costs and duties

- Free: registration, certification, Microsoft's signature, updates.
- VB-CABLE is donationware with its own terms.
- Duties: keep the description true, keep the [privacy policy](PRIVACY.md)
  reachable, fix problems Microsoft reports, and repeat the ID check if asked.

## What is prepared

- `packaging/msix`: manifest and icons.
- `scripts/build-msix.ps1`: builds the unsigned package. It uploads nothing.
- `scripts/test-msix.ps1`: installs, starts and removes it on a GitHub machine.
  Results are in [STATUS.md](../STATUS.md).
- `scripts/check-certification.ps1`: judges the report of Microsoft's kit. A missing
  or incomplete report counts as *not checked*, never as a pass.
- The texts below.

Result of Microsoft's *Windows App Certification Kit* on 23 December 2026: overall
**Warning**, our verdict **REVIEW**. All required checks pass except one warning. It says the program file
does not declare support for different screen scales. The app sets this when it
starts, which the kit probably does not see. One optional check fails, because
parts of the .NET runtime and its start file are able to start other programs.
Passing this kit does not mean that Microsoft will approve the app.

The package from GitHub Actions has a **test identity**. The Store would refuse it,
and Windows refuses to install it because it is unsigned.

## Steps, when the owner decides to go on

1. Choose a new name and register.
2. Reserve the name in Partner Center. Open *Product identity* and copy the three values.
3. Build with them:

   ```powershell
   .\scripts\build-msix.ps1 -DisplayName "NEW NAME" -IdentityName "..." -Publisher "CN=..." -PublisherDisplayName "..."
   ```

4. Choose **Private audience** and add your own Microsoft account.
5. Fill in the texts below, check every sentence, then submit.
6. Test the app from the Store on the laptop with the
   [physical testing guide](PHYSICAL_TESTING.md) before thinking about a public release.

## Draft description

> Requires the free VB-CABLE virtual audio driver by VB-Audio (not included,
> donationware) to use the phone as a microphone in other programs. Also requires
> the free companion app on an Android phone.
>
> NEW NAME turns your Android phone into a wireless microphone for your PC, over
> your own Wi-Fi, a phone hotspot or Bluetooth.
>
> - Pair once with a QR code
> - Encrypted connection directly from phone to PC
> - Reconnects by itself after short interruptions
> - Level meter, volume boost and a test of the microphone path
> - No account, no cloud, no recordings, open source

Before using it, delete every feature that has not been verified on real devices.

## Draft certification notes

> This product depends on a non-Microsoft driver: VB-CABLE by VB-Audio Software
> (https://vb-audio.com/Cable/). The user installs it separately. The product does
> not include, download or install it. Without it, the app starts, explains what is
> missing, and can play to any other output device the user selects.
>
> runFullTrust: this is a Windows Forms desktop app. It runs without administrator
> rights and installs no driver or service.
>
> microphone: used only by the button "Test microphone path", which plays a tone
> into the chosen device and records it again for about three seconds, in memory only.
>
> Firewall rule: TCP and UDP port 8765, private networks only, so that the paired
> phone can connect.
>
> Testing without a phone: start the app and choose "Pair phone" to see the code.
> Source code: https://github.com/hamza-x82ik/PocketMic

[free]: https://blogs.windows.com/windowsdeveloper/2025/09/10/free-developer-registration-for-individual-developers-on-microsoft-store/
[verify]: https://learn.microsoft.com/en-us/partner-center/enroll/complete-identity-verification
[policy]: https://learn.microsoft.com/en-us/windows/apps/publish/store-policies
[other]: https://apps.microsoft.com/detail/9P660J3VWXGS
[visibility]: https://learn.microsoft.com/en-us/windows/apps/publish/publish-your-app/msix/visibility-options
[cert]: https://learn.microsoft.com/en-us/windows/apps/publish/publish-your-app/msix/app-certification-process
