# The new interface: what was built and checked

23 December 2026, branch `feature/native-ui`, based on `1ff1b56`. Design: package v2. The tests
below belong to `229f9d0`, those of the lock screen to `b7f7da6`. The pictures were taken again on
`89ddfdd`, after the new name. The comparison with the design was made before and was not repeated,
because only words changed. The button *Open VB-Audio's website* has its own words by the owner's decision.

**Nothing here was checked on a real phone or on the owner's Windows.** The phone screens
were drawn on a PC with the real app code. The Windows window was drawn on a GitHub
computer, because Smart App Control blocks unsigned programs on the development laptop.
The real apps also ran on GitHub, on an Android 13 emulator and on Windows, and showed the
new screens there.
All names, addresses and levels in the pictures are made-up samples.

## Pictures

| | |
|---|---|
| Phone, main screen | ![](docs/ui/phone-main-dark.png) |
| Phone, pairing | ![](docs/ui/phone-pairing-dark.png) |
| Phone, light theme and panels | ![](docs/ui/phone-panels-light.png) |
| Phone, 320 px wide with text of 160 % | ![](docs/ui/phone-large-text.png) |
| Lock-screen page on an Android 13 emulator | ![](docs/ui/lock-page-emulator.png) |
| Notification on that lock screen | ![](docs/ui/lock-card-emulator.png) |
| Windows, main window | ![](docs/ui/windows-main-dark.png) |
| Windows, dialogs, pairing, diagnostics | ![](docs/ui/windows-dialogs-dark.png) |
| Windows, light theme | ![](docs/ui/windows-light.png) |
| Windows, contrast theme | ![](docs/ui/windows-contrast.png) |
| Windows, text of 200 % | ![](docs/ui/windows-text-200.png) |

## Screens of the design

**Phone, 44 reference pictures**

| Screens | Result |
|---|---|
| First launch, why the camera, scanner with every message, typed details, six-digit code, fingerprint, mismatch, Bluetooth choice and its problems | Built |
| Ready, connecting, live, quiet, too loud, muted, phone call, reconnecting, also while muted, timed out, laptop forgot this phone | Built |
| Sensitivity, connection, locked while live, laptop address, screen-off help, notifications blocked, microphone denied, forget | Built |
| Stopping | Not a screen of its own. The button and the picture say "Stopping" until Android has released the microphone |
| Countdown while reconnecting, laptop output lost, pairing not saved | Only in the previews. The app has no such information, see BACKEND_REQUIREMENTS.md |
| Lock screen: live, muted, reconnecting, also while muted | Built twice: as Duovaaz's own page and as the opened notification |
| Lock screen: laptop output lost | Not built. The phone does not get this information, see BACKEND_REQUIREMENTS.md |
| Permission questions, keypad | The real ones of Android |

**Windows, 26 reference pictures**

| Screens | Result |
|---|---|
| Setup in three steps, waiting, live, muted, connection lost, output missing, output in use | Built |
| Output chooser, warning for loudspeakers, path test with cancel, forget, forget failed, pairing, typed pairing, code expired, diagnostics, tray menu | Built |
| "Restart Windows" and the countdown after a lost connection | Only in the previews |
| Message after the first closing, administrator question | The real ones of Windows |
| Help if Windows blocks Duovaaz | A blocked app cannot show it. It is in docs/TROUBLESHOOTING.md |
| Example voice app, desktop, toolbar, walkthroughs | Not built, as decided |

## Lock screen

- **Page.** It appears if the phone is locked while Duovaaz is open and a session is running.
  It is a separate window with Mute or Unmute, Stop and Unlock. The rest of the app stays behind
  the lock. Unlock opens Android's own question for the PIN or finger. The page closes when the
  session ends or the phone is unlocked. Back leads to the normal lock screen. It does not keep
  the screen on.
- **Notification.** It is always there during a session. Android shows it closed at first, with
  the status only. One tap on the small arrow opens it with the two buttons.
- Both take their words from one place, `ui/SessionCard.kt`.
- **Unmute needs the owner.** On a locked phone, Unmute asks for the PIN or finger first, on the
  page and in the notification. The service also refuses the command itself while the phone is
  locked. Mute and Stop work at once. In the design, Unmute did not ask. The owner decided this.
- **Hidden details.** If the user hides the contents of notifications on the lock screen, the
  notification has only one line with the status, Mute or Unmute and Stop, and nothing names the
  laptop. The page then says "Sending to your laptop".

## Animations

Both programs were saved in steps of 20 ms and compared with the prototype at the same times.

| Animation | Prototype | Phone | Windows |
|---|---|---|---|
| Press of a button | 180 ms to 96 % | Same | Same |
| New status: colour and growing word | 400 ms | Same | Same |
| Panel slides in | 420 ms | Same | None in the design |
| Switch | 280 ms | Same | None in the design |
| Test in progress | 1.1 s per pass | None in the design | Built like it, not compared step by step |
| Animations turned off | Nothing moves | Same | Same |

On the phone everything starts one or two pictures (about 20 to 35 ms) later than in a
browser. In real time the Windows window drew 20 pictures in 400 ms on GitHub's computer.

## Differences to the design

| Where | Difference | Why |
|---|---|---|
| Phone, notification | A round icon, a small arrow and an indent | Android 12 and newer add them to every notification |
| Phone, lock-screen page | The date is written in the way of the phone's language, for example "Wednesday, December 23" | It is the real date |
| Windows | Words have slightly other widths than in the reference pictures | Those were made without the font Segoe UI that HANDOFF.md asks for |
| Windows | A grey "maximise" sign in the title bar, square corners in the pictures | The real title bar. Windows 11 rounds the corners on normal computers |
| Windows, set up sound output | An additional button "Choose an output" | Without it, somebody with another virtual cable could not go on |
| Windows, diagnostics | An additional link "Copy details" | The old window allowed copying for problem reports |
| Windows, connection lost | "Test microphone path" is possible, and no countdown | The receiver has already ended the session, and the time is not known |
| Windows, forget failed | Says that the phone is locked out now, but could return after a restart | That is what really happens |
| Windows | An additional state "Pairing problem" | The program has this case, the design does not |
| Windows | "Pair again" is hidden while pairing is not possible | No dead buttons |
| Windows | No shadow around dialogs | Windows Forms has none |

## Tests

| What | Where | Result |
|---|---|---|
| Windows tests, 11 of them new for the window | GitHub | 129 of 129 pass |
| Phone screens: mute, stop, back, texts, level meter, lock-screen page | GitHub and laptop | 22 of 22 pass |
| Phone core (55 tests), Android lint, debug and release app | GitHub | Pass |
| App on an Android 13 emulator, unchanged tests with the new screens | GitHub | 21 of 21 pass |
| Lock-screen page and notification on that emulator, locked with a PIN, real taps | GitHub | 18 of 18 pass |
| Phone code to Windows receiver | GitHub | 6 of 6 pass, simulated sound |
| Store package installs, starts and uninstalls | GitHub | Pass, test signature only |
| QR code in the pictures (dark, light, large text, 150 % scale, contrast theme) | Laptop | All 5 readable |
| Contrast, calculated | Laptop | Text at least 4.8 to 1, outlines at least 3.3 to 1 |

What the new tests protect: mute counts one frame after Start; a second tap that arrives
before the screen has changed stays muted; Stop is there in every state of a session; only real
sound looks live; the output chooser never picks by itself and Enter never chooses
loudspeakers; Escape closes every dialog; everything fits into the window. On the locked
phone: no sound after Mute, also after reconnecting; Stop ends the session; Unmute does nothing
without the right PIN; hidden details stay hidden; a wrong PIN does not unlock; there is no page without a session or if another app was open; nothing but its buttons
can be pressed; the screen still turns off; buttons keep their size with text of 200 %.

## Not checked

- Real phone, real laptop, real microphone, camera, Bluetooth.
- The lock screen of Samsung. It can show notifications differently from the emulator.
- Unlocking with a finger. The emulator test uses a PIN.
- The notification on Android 8 to 11, where the card draws its own title line.
- TalkBack and Narrator. Names and roles are set, but nobody has listened to them.
- Windows 10. It has no "Segoe UI Variable", so the window then uses "Segoe UI".
- Several monitors with different scales.

## Known weaknesses

- If the button has already changed from Mute to Unmute, a second tap unmutes. That was
  always so, and the design forbids ignoring taps. On a locked phone it asks for the PIN.
- The one-line notification for hidden details lets its text grow by 10 % at most. Otherwise
  both buttons would not fit.
- "Connection lost" on Windows stays for up to 60 seconds, even if the phone was stopped
  meanwhile. Windows cannot know that.
- With text of 200 % most Windows pages have to scroll.

## Try it

- Phone screens, clickable, with sample data: `cd android`, then `./gradlew :ui-preview:tryIt`
- Pictures: `./gradlew :ui-preview:pictures` and `:motion`. The Windows pictures are in the
  results of the GitHub run "Interface previews".
