# Roadmap

**Duovaaz** = *duo* + *awaaz* (آواز, Urdu for voice or sound).
Tagline: *Audio goes both ways.* That is the goal. **Today, sound goes one way only:
from the phone to the PC.**

| Direction | State |
|---|---|
| Phone as a wireless microphone for the PC, over Wi-Fi or a hotspot | Built and tested automatically. Not yet tried on real devices |
| The same over Bluetooth | Built. Not yet tried on real devices |
| Phone as a wireless speaker for the PC | **Does not exist.** Planned |
| Both at the same time | **Does not exist.** Planned |

Until a row is built and has worked on real devices, neither the apps nor the Store listing
may offer it. For the same reason the tagline does not appear in the apps or in the listing yet.

## Order

1. Try the microphone on real devices, including the next-day test and Bluetooth.
2. First signed releases, see [STORE.md](STORE.md) and [ANDROID_RELEASES.md](ANDROID_RELEASES.md).
3. Speaker over Wi-Fi.
4. Both directions over Wi-Fi.
5. Speaker and both directions over Bluetooth, if there is enough room for the sound.

## Questions to answer before the speaker is built

- **Protocol.** Version 1 carries sound from the phone to the PC only. The other direction needs
  a new version that still understands older apps.
- **Choice of sound on Windows.** Everything the PC plays, or a virtual cable that the user selects?
- **Echo.** With both directions, the phone's microphone hears the phone's own speaker.
- **Permission.** Sound from the PC can be private. The user must start it, see that it runs
  and be able to stop it, like the microphone today.
- **Delay.** Films need picture and sound at the same time, calls need a short delay.
- **Bluetooth.** Whether one connection has room for two directions must be measured.
