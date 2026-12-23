# Troubleshooting

| Problem | What to do |
|---|---|
| "Part of this app has been blocked" or the app does not start | Smart App Control or Defender stops builds that Windows does not trust yet. Delete the blocked copy and wait for a signed release. Your pairing stays saved. Do not turn off Smart App Control, Defender or the firewall. See [SIGNING.md](SIGNING.md). |
| Phone says the laptop cannot be reached | Both must be on the same network. Guest and campus networks often block devices from seeing each other: use the phone's hotspot or Bluetooth. Then check the firewall rule in [INSTALL.md](INSTALL.md). |
| It worked yesterday but not today | The laptop probably has a new address. The app searches for it automatically. If that fails, open *Connection*, *Laptop address* on the phone and type the address shown under Diagnostics on the laptop. |
| "This is not the paired laptop" | The laptop's PocketMic settings were deleted, or it is another computer. Choose *Connection*, *Forget this laptop* on the phone and pair again. |
| "Set up sound output" and there is no *Pair phone* button | The PC needs a sound output first. Install VB-CABLE or choose an output. PocketMic notices a new device by itself after a few seconds. |
| "Audio output unavailable" | The chosen output is missing or switched off. Connect or enable it again, or press *Choose output*. Check that CABLE Input is enabled in the Windows sound settings. PocketMic never switches by itself. |
| "PocketMic is already running" | Look for its icon next to the clock. The window and the console program cannot run together. |
| "The phone wasn't removed" after *Forget phone* | Another program holds the pairing file. The phone is locked out for now. Press *Forget phone* again before you restart PocketMic. |
| The lock screen shows the normal clock instead of the PocketMic page | The page only appears if PocketMic was open when you locked the phone. Otherwise use the PocketMic notification: tap its small arrow to see Mute and Stop. |
| Phone shows "Notifications are off" | The microphone works, but the notification with Mute and Stop is missing. Then the lock screen has these buttons only if PocketMic was open when you locked the phone. Tap the message to allow notifications. |
| Unmute asks for the PIN or fingerprint | That is on purpose. Nobody else can switch the microphone on while the phone is locked. |
| The lock screen says "your laptop" instead of its name | Android is set to hide the contents of notifications on the lock screen. |
| "Audio output in use" on the laptop | Another program has taken the output for itself alone. Close it or choose another output. |
| Connected and live, but the voice app hears nothing | Select **CABLE Output** in that app. Check Windows Settings, Privacy & security, Microphone. Run *Test microphone path*. |
| It stops when the screen is off | Set the app's battery use to *Unrestricted*. |
| "Interrupted" on the phone | A call or another app is using the microphone. It continues by itself afterwards. |
| Bluetooth: laptop cannot be reached | Pair in the system settings, keep PocketMic running on the PC, and select the laptop in the phone app. Diagnostics must show *Bluetooth: Ready*. |
| Bluetooth sound breaks up | Turn off *High quality*. Bluetooth headphones share the same radio, so try without them. |
| You hear yourself | The output is set to speakers. Choose CABLE Input. |
| The delay keeps growing | It should not: old sound is thrown away above 100 ms. Please report it with the text from *Diagnostics*, *Copy details*. |

Diagnostics contain no sound, codes or passwords, but they do show local network
addresses and the phone's name.
