# Testing Duovaaz on real devices, step by step

You need no programming knowledge. Plan about one hour for parts 1 to 5, and ten
minutes on the next day. Write the results in the table at the end. "It failed"
is a useful result: write down exactly what you saw.

**You need:** the Android phone and its cable, a Windows PC, headphones, and a
Wi-Fi network at home. Not a guest, hostel or campus network, because those often
stop devices from seeing each other.

**Safety rules**

- Do not switch off Windows Defender, Smart App Control or Play Protect. If one of
  them blocks Duovaaz, stop, take a photo and write it down.
- Use headphones, not speakers. Speakers can cause a loud whistle.
- Never send anyone the QR code, the 6-digit code or a photo of them.

## Part 1: Can the PC run it? (2 minutes)

The Windows app is not signed yet. With Smart App Control on, Windows will
probably block it.

1. Unpack `Duovaaz-windows-x64-unsigned.zip` (right-click, **Extract All**).
2. Open the folder and double-click `Duovaaz.exe`.

| You see | Do this |
|---|---|
| A window with the title "Duovaaz" | Go to part 2. |
| "Part of this app has been blocked" or similar | Stop here. This is expected and nothing is broken. The choices are in [SIGNING.md](SIGNING.md). |
| Windows Firewall asks for permission | Tick **Private networks** only, then **Allow**. |

## Part 2: Install the virtual cable (10 minutes)

VB-CABLE is a separate free program. It passes the sound to Discord, Zoom and others.
It is a driver and needs administrator rights, so decide yourself whether to install it.

1. Open <https://vb-audio.com/Cable/> and download the Windows version.
   Use only this website. Take `VBCABLE_Driver_Pack46.zip` or a newer one, not the "old package".
   Older versions have a [serious security hole](https://nvd.nist.gov/vuln/detail/CVE-2026-124019).
2. Right-click the ZIP file, **Extract All**. Do not start it from inside the ZIP.
3. Right-click `VBCABLE_Setup_x64.exe`, **Run as administrator**, **Install Driver**.
4. Restart the PC.
5. Click the speaker symbol in the taskbar and select your normal speakers or
   headphones again. Windows sometimes switches to the cable by itself.
6. Start Duovaaz. The title should say "No phone paired", and the steps *Virtual cable*
   and *Sound output* should be marked as done.
7. Click **Test microphone path**, then **Play test tone**. **Pass:** it says
   "The cable path works".

## Part 3: Install the phone app (5 minutes)

1. Connect the phone with its cable, choose **File transfer** on the phone, and copy
   the APK file into the phone's *Download* folder.
2. On the phone, open **My Files**, *Download*, and tap the APK.
3. Android asks whether My Files may install apps. Allow it, go back, tap **Install**.
   Afterwards you can take this permission away again.
4. If Android says the app conflicts with an existing one, uninstall the older
   one first. It may still be called PocketMic.

## Part 4: First connection (10 minutes)

1. Connect the PC and the phone to the same Wi-Fi.
2. On the PC: Settings, Network & internet, your Wi-Fi, choose **Private network**.
   Do this only at home.
3. On the PC, click **Pair phone**. A QR code appears.
4. On the phone, open Duovaaz, tap **Scan QR code**, allow the camera, scan.
5. Tap **Start** and allow the microphone and notifications.
6. Speak. **Pass:** both show "Live" and the level bar moves.
7. Open the Windows app **Sound Recorder**, select **CABLE Output** as the
   microphone, and record 30 seconds of speech. Listen with headphones.
   **Pass:** you understand every word, without crackling or gaps.
8. Tap **Mute**, record 5 seconds, tap **Unmute**. **Pass:** silence, then sound,
   and no old word after unmuting. Then tap Stop, tap **Start** and at once **Mute**, and
   speak. **Pass:** nothing is recorded until you unmute.
9. In Discord, Zoom or another voice app, select **CABLE Output** as the microphone.
   Test it with the app's own microphone test.

## Part 5: Does it survive problems? (30 minutes)

| Nr. | Do this | Pass if |
|---|---|---|
| 5.1 | Lock the phone for 10 minutes while you record | No gaps, still live |
| 5.2 | Switch the phone's Wi-Fi off for 10 seconds, then on | Live again within 15 seconds, no old speech is replayed |
| 5.3 | Tap Stop and Start 20 times | It connects each time |
| 5.4 | Have someone call you, then hang up | "Interrupted" during the call, live again afterwards |
| 5.5 | Quit Duovaaz on the PC (tray icon, right-click, Quit), start it again within 30 seconds | Live again without pairing |
| 5.6 | Unplug the internet cable of the router, but leave the router on | Everything still works |
| 5.7 | While live, click **Forget phone** on the PC, then restart Duovaaz and tap Start | Silent at once. The phone is refused until you pair again |

If 5.1 fails on a Samsung phone: Settings, Apps, Duovaaz, Battery,
**Unrestricted**, then try again and write down both results.

## Part 6: The next day (10 minutes)

This is the most important test.

1. In the evening, restart both devices. Do not uninstall or change anything.
2. On the next day, start Duovaaz on the PC and tap **Start** on the phone.
3. **Pass:** it connects without pairing again. Repeat on three days.

## Part 7: Bluetooth (15 minutes, after part 6)

1. Pair phone and PC in the normal Bluetooth settings of Windows and Android.
2. Switch off Wi-Fi and mobile data on the phone.
3. In the Duovaaz phone app, tap **Stop** first, because the choice is locked while it
   is live. Under **Connection**, choose **Bluetooth** and select the PC.
4. Tap **Start** and repeat steps 6 to 8 of part 4.
   **Pass:** every word is clear. A slightly duller sound is normal.

## If something fails

1. On the PC, click **Diagnostics**, then **Copy details**, and paste the text into a
   file **before** you restart anything.
2. Write down the time, what you did, and the exact message.
3. Before you post the text publicly, remove network addresses and the phone's name.
4. Look into [TROUBLESHOOTING.md](TROUBLESHOOTING.md).

## Results

Phone and Android version: ____________ PC and Windows version: ____________

Duovaaz build (date or commit): ____________

| Test | Date | Pass or fail | What I saw |
|---|---|---|---|
| 1 Windows app starts | | | |
| 2 Test microphone path | | | |
| 4.6 Live and level bar moves | | | |
| 4.7 Clear recording | | | |
| 4.8 Mute | | | |
| 4.9 Voice app | | | |
| 5.1 Locked phone | | | |
| 5.2 Wi-Fi lost | | | |
| 5.3 20 starts | | | |
| 5.4 Phone call | | | |
| 5.5 PC app restarted | | | |
| 5.6 No internet | | | |
| 5.7 Forget phone | | | |
| 6 Next day, day 1 / 2 / 3 | | | |
| 7 Bluetooth | | | |

Only after 4.7 passes may the project say that Wi-Fi mode works on real devices.
