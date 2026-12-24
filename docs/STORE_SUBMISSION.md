# Store submission: what to enter

Drafts for Partner Center. **Check every sentence before you
submit it.** Delete what has not worked on your own devices. The reasons are in [STORE.md](STORE.md).

## Order

1. Decide about the name of the GitHub repository first ([RENAMING.md](RENAMING.md)), because its
   address appears in this form.
2. Register, reserve the name **Duovaaz**, open *Product identity* and copy the three values. They are not secret.
3. Build the package on a PC with the Windows SDK, or ask for a GitHub build with these values:

   ```powershell
   .\scripts\build-msix.ps1 -DisplayName "Duovaaz" -IdentityName "..." -Publisher "CN=..." -PublisherDisplayName "..."
   ```

4. In *Engage, Customer groups*, create a **known user group** with the Microsoft accounts of
   the testers, your own included. Ask them first.
5. Fill in the pages below. Submit only when every box of the last list is ticked.

## Pricing and availability

| Field | Entry |
|---|---|
| Audience | **Private audience**, your group. Do this first, it cannot be chosen after a public release |
| Markets | All, or only the countries of your testers |
| Price | Free, no trial |

## Properties

| Field | Entry |
|---|---|
| Category | Utilities & tools |
| Personal information? | **Yes.** The app receives your voice and the name of your phone |
| Privacy policy | `https://github.com/hamza-x82ik/PocketMic/blob/main/docs/PRIVACY.md` (public. The version on `main` still has the old name until this branch is merged) |
| Website | `https://github.com/hamza-x82ik/PocketMic` |
| Support contact | `https://github.com/hamza-x82ik/PocketMic/issues` |
| Purchases outside the Store | No |
| Tested for accessibility | **No**, until it has been tried with a screen reader on a real PC |
| Install on other drives | Yes |
| Automatic backup to OneDrive | **Must be unticked.** It is ticked by default. The data contains the PC's identity key and the pairing. See [STORE.md](STORE.md) |
| Needs a driver that is not from Microsoft | **Yes**, if the form asks |
| Minimum hardware | Leave the microphone empty. The PC does not need one |

## Age rating

Category: utility, not a game. Expected answers, but read each question yourself:

- Violence, fear, sexual content, bad language, drugs, gambling: no.
- Users talk to each other or share content through the app: no. It connects your own phone to
  your own PC. Other programs do the rest.
- Shares the location, sells something, opens the internet freely: no.

## Store listing (English, United States)

**Description**

> Requires the free companion app on an Android phone. To use the phone as a microphone in
> other programs, the free VB-CABLE virtual audio driver by VB-Audio (donationware, not
> included, version 3.5.2.0 or newer) must also be installed.
>
> Duovaaz turns your Android phone into a wireless microphone for your Windows PC. The
> sound goes directly from the phone to the PC, over your own Wi-Fi, a phone hotspot or Bluetooth.
>
> - Pair once with a QR code
> - Encrypted connection between phone and PC
> - Mute and unmute on the phone
> - Level meter, volume and a test of the microphone path
> - No account, no ads, no cloud, no recordings
> - Open source (MIT License)
>
> Early test version. Phone and PC must be near each other or in the same network.
>
> VB-CABLE is a product of VB-Audio Software. Duovaaz is not connected with VB-Audio.

**Short description**

> Use your Android phone as a wireless microphone for your PC. Encrypted, without an account.
> Needs the companion app and, for other programs, the free VB-CABLE driver.

**Search terms** (at most seven): `phone microphone`, `wireless mic`, `android microphone`,
`wifi microphone`, `bluetooth microphone`, `virtual cable`, `open source`

Do not use the tagline *Audio goes both ways* here yet. Sound goes only from the phone to the PC
today, and policy 10.1.1 wants a listing that describes the product as it is.

**Pictures**

- Screenshot, at least one, 1366 x 768 or larger: `listing-picture.png` from the GitHub build
  is a photograph of the real installed app. Better
  ones with a connected phone can follow after your own test. Do not use design drawings or
  windows with invented values.
- App tile, 300 x 300: `packaging/store/tile-300.png`, scaled from the supplied logo.

**Copyright**: Copyright (c) 2026 Muhammad Hamza Ali

**Licence terms**: `https://github.com/hamza-x82ik/PocketMic/blob/main/LICENSE`

## Restricted capability: runFullTrust

> This is an ordinary Windows Forms (.NET) desktop program in an MSIX package. It needs full
> trust to play sound through WASAPI, to receive the paired phone's connection on the local
> network and Bluetooth, and to show an icon next to the clock. It runs as the normal user. It never asks
> for administrator rights and installs no driver and no service.

## Notes for certification

> DRIVER DEPENDENCY (policy 10.2.4). To act as a microphone in OTHER programs, the product
> depends on a non-Microsoft driver: VB-CABLE by VB-Audio Software, https://vb-audio.com/Cable/
> (version 3.5.2.0 or newer). The user installs it separately and by choice. The product does
> not contain, download or install it. One button opens the website of its maker, nothing else. This
> dependency is stated at the beginning of the description. We ask you to consider it under 10.2.4.
> VB-Audio's answer about WHCP: [ENTER THE ANSWER, OR WRITE "asked, no answer yet"].
>
> WITHOUT THE DRIVER the product starts and works: choose any other output, for example
> headphones, and the phone's sound is played there.
>
> HOW TO TEST
> 1. Install the companion app on an Android phone (Android 8 or newer): [LINK TO THE APK]
> 2. Connect the phone and the PC to the same private Wi-Fi.
> 3. On the PC, start the product. Without the driver it says "Set up sound output". Choose
>    "Choose an output" and select headphones. No driver is needed for this test.
> 4. Choose "Pair phone" and scan the QR code with the phone app.
> 5. Tap Start on the phone and speak. The meter on the PC moves and the sound is played.
> No account or server is needed. A video of these steps: [LINK, IF THERE IS ONE]
>
> microphone capability: used only when the user starts "Test microphone path". It plays a tone
> into the chosen output and records it again for about three seconds, in memory only.
>
> Firewall rule: TCP and UDP port 8765, incoming, private networks only. The rule itself is not limited
> to one phone. The product accepts sound only from the paired phone, after TLS and its credential.
>
> This is a first private release for a small group of testers. Source code:
> https://github.com/hamza-x82ik/PocketMic

## Question to VB-Audio

Send it yourself, through the contact page on vb-audio.com, before you submit.

> Hello, I develop a small, free, open-source app that plays sound into VB-CABLE. It does not
> include or install your driver, it only links to your website. For the Microsoft Store, I have
> to say whether the driver is certified. Is the Windows 10/11 x64 driver of VB-CABLE 3.5.2.0
> certified through the Windows Hardware Compatibility Program (WHCP, with HLK tests), or is
> it attestation signed? May I quote your answer to Microsoft? Thank you!

## Before you press Submit

- [ ] The name Duovaaz is reserved, and both apps, the guides, the privacy policy and the listing use it
- [ ] The package was built with the real identity values and passed the GitHub test
- [ ] The testers' download link for the phone app works in a private browser window
- [ ] The phone app from that link pairs with exactly this PC version (protocol version 1)
- [ ] The listing offers only the microphone. No speaker, no "both ways"
- [ ] The review of the new interface is finished, and the package is built from the reviewed commit
- [ ] The driver is named in the description **and** in the notes
- [ ] Private audience is chosen, and your own Microsoft account is in the group
- [ ] Backup to OneDrive is unticked, accessibility is unticked
- [ ] No page asks for money

## After certification

1. Add the testers, send them the private link. They open it with their Microsoft account.
2. Install it on both laptops from the Store. Write down whether Smart App Control stays quiet.
3. Do [PHYSICAL_TESTING.md](PHYSICAL_TESTING.md). Only then think about a public release.

If Microsoft refuses it, read the policy number in the report first and change nothing in a hurry.
If the reason is 10.2.4, answer with VB-Audio's reply and ask for the case-by-case decision.
