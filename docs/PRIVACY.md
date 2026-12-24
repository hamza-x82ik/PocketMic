# Privacy policy

Valid from 23 December 2026 for the Duovaaz apps for Android and Windows.

**Duovaaz collects no data. The developer receives nothing.** There is no
account, no advertising, no analytics and no server.

| Data | What happens to it |
|---|---|
| Sound from the phone's microphone | Sent encrypted from your phone to your paired PC while the microphone is on. Never saved. On the PC it goes to the output device you chose, where other programs can use it. |
| Phone name and a random phone number for this app ("device ID") | Stored on your PC so that it recognises your phone. |
| Pairing keys | Stored encrypted on the phone. The PC stores only a hash of the phone's key. |
| PC name and network address | Stored on the phone so that it finds your PC again. |
| Camera | Used only while you scan the QR code. No picture is saved. |
| Name of the chosen sound device, volume | Stored on your PC as settings. |
| Diagnostics | Shown on your PC. They leave it only if you copy them somewhere. |

The Windows button **Test microphone path** plays a tone into the chosen device,
records that device for about three seconds in memory, and then forgets it.

**Your control.** Stop ends the sending at once and tells Android to release the microphone. The app
says "Mic off" only when this has really happened. It usually takes a moment. If Android has not done
it after three seconds, the app warns you. *Forget phone* on the PC and
*Forget this laptop* on the phone delete the pairing. Uninstalling the phone app
deletes its data. On the PC, also delete `%LOCALAPPDATA%\PocketMic` (see
[INSTALL.md](INSTALL.md)). A version from the Microsoft Store deletes its data by itself.

VB-CABLE and your voice apps are other companies' products with their own policies.

Questions: open an issue at <https://github.com/hamza-x82ik/PocketMic/issues>.
Do not put private information in an issue, because everyone can read it.
