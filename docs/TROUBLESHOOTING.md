# Troubleshooting

| Problem | What to do |
|---|---|
| "Part of this app has been blocked" or the app does not start | Smart App Control blocks unsigned programs. See [SIGNING.md](SIGNING.md). |
| Phone says the laptop cannot be reached | Both must be on the same network. Guest and campus networks often block devices from seeing each other: use the phone's hotspot or Bluetooth. Then check the firewall rule in [INSTALL.md](INSTALL.md). |
| It worked yesterday but not today | The laptop probably has a new address. The app searches for it automatically. If that fails, open *Address* on the phone and type the address shown under Diagnostics on the laptop. |
| "This is not the paired laptop" | The laptop's PocketMic settings were deleted, or it is another computer. Choose *Forget this laptop* and pair again. |
| "Step 1 of 2: sound output" and *Pair phone* is grey | The PC needs a sound output first. Install VB-CABLE or choose a device. PocketMic notices a new device by itself after a few seconds. |
| "The output device you chose before is not available" | Connect or enable it again, or choose another one. PocketMic never switches by itself. |
| "PocketMic is already running" | Look for its icon next to the clock. The window and the console program cannot run together. |
| "Its pairing file could not be deleted" | Another program holds the file. The phone is locked out for now. Press *Forget phone* again before you restart PocketMic. |
| Phone shows "Notifications are off" | The microphone works, but Android hides the notification with the Stop button. Tap the button on that card to allow notifications. |
| "Sound problem" on the laptop | The chosen device is missing or in use. Check that CABLE Input is enabled in the Windows sound settings. |
| Connected and live, but the voice app hears nothing | Select **CABLE Output** in that app. Check Windows Settings, Privacy & security, Microphone. Run *Test microphone path*. |
| It stops when the screen is off | Set the app's battery use to *Unrestricted*. |
| "Interrupted" on the phone | A call or another app is using the microphone. It continues by itself afterwards. |
| Bluetooth: laptop cannot be reached | Pair in the system settings, keep PocketMic running on the PC, and select the laptop in the phone app. Diagnostics must show *Bluetooth: ready*. |
| Bluetooth sound breaks up | Turn off *High quality*. Bluetooth headphones share the same radio, so try without them. |
| You hear yourself | The output is set to speakers. Choose CABLE Input. |
| The delay keeps growing | It should not: old sound is thrown away above 100 ms. Please report it with the Diagnostics text. |

Diagnostics contain no sound, codes or passwords, but they do show local network
addresses and the phone's name.
