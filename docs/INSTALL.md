# Installation

## Windows

1. Download VB-CABLE from the official page, https://vb-audio.com/Cable/. Unpack
   it, right-click `VBCABLE_Setup_x64.exe`, choose *Run as administrator*, and
   restart Windows. Use version 3.5.2.0 (Pack46, November 2026) or newer. Older ones
   have a [serious security hole](https://nvd.nist.gov/vuln/detail/CVE-2026-124019).
   To check: Device Manager, *Sound, video and game controllers*, VB-Audio Virtual
   Cable, Properties, Driver.
2. Copy the Duovaaz folder anywhere, for example to your Documents, and start
   `Duovaaz.exe`. No administrator rights are needed.
3. Windows Firewall asks once whether to allow Duovaaz. Allow it only for the
   kind of network you use. To add a narrow rule yourself, run this in
   PowerShell as administrator, with your own path:

   ```powershell
   New-NetFirewallRule -DisplayName "Duovaaz" -Direction Inbound -Action Allow -Program "C:\path\to\Duovaaz.exe" -Profile Private -RemoteAddress LocalSubnet
   ```

   The rule applies only if Windows treats your network as *Private* (Settings,
   Network & internet, your network). Bluetooth mode needs no firewall rule.
4. Choose **Test microphone path**. It plays a quiet tone into the cable and
   checks that it comes out at the other end.

## Phone

1. Copy the APK to the phone and open it. Android asks you to allow installing
   from this source. You can withdraw that permission afterwards.
2. Open Duovaaz and scan the code shown by **Pair phone** on the PC.
3. On Samsung phones: Settings, Apps, Duovaaz, Battery, **Unrestricted**.
   Otherwise the phone may stop the microphone after a while.

For Bluetooth, first pair phone and PC in the normal Bluetooth settings.

## Updating

Quit Duovaaz from the tray icon, replace the files, start it again. Install a
new APK over the old one. The pairing is kept if both were signed with the same
key. The first test builds were not: uninstall the old one first.

If you used this program while it was called PocketMic, see
[RENAMING.md](RENAMING.md). The pairing on the PC stays.

## Uninstalling

1. On the phone, uninstall the app. This deletes its settings and key.
2. On the PC, choose **Forget phone**, quit Duovaaz, and delete its folder and
   `%LOCALAPPDATA%\PocketMic` (the folder keeps the project's first name).
3. Remove the firewall rule named Duovaaz, if you added one.
4. VB-CABLE has its own uninstaller in the same setup program.

Duovaaz never changes your default sound devices. If Windows switched to CABLE
Input after installing VB-CABLE, select your speakers again in the sound settings.
