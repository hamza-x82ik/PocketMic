# Handoff for the review: new interface and new name

Branch `feature/native-ui`, based on `1ff1b56` (`fix/codex-audit`). Not merged. `main` is unchanged.

| Commit | Content |
|---|---|
| `2e44a05`, `1dcc41a`, `4bbb1b2`, `2fff6d9` | Design systems and the main screens |
| `b9c3131`, `aac3a29` | Windows animations and saving their steps |
| `ebf19e8`, `ac5502b`, `999df6b` | All phone screens, colour mixing, tests |
| `6a8a3f9`, `774a58d`, `229f9d0` | All Windows screens, connection with the receiver, corrections |
| `5eb5df8`, `8b7f7ff` | The card in the notification |
| `a5c9260` | Duovaaz's own page on the lock screen |
| `9ae6974`, `e1cdff0`, `7d50590` | Corrections of the new lock-screen tests |
| `4547dfd` | Unmute on a locked phone needs the PIN or finger. Hidden details stay hidden |
| `cb35400` | Correct text if notifications are off |
| `77cc114` | Dark colour of the notification without details |
| `f9c47ff`, `9c349de`, `e564786`, `b7f7da6` | Tests for these points and corrections of the tests |
| `f1d425c`, `a184a7a`, `1e43b58` | Test guide, Store package: screen scaling, picture, clean uninstall |
| **after `1e43b58`** | **The new name Duovaaz, and the way to signed Android releases** |

Tests and pictures belong to `229f9d0`, those of the lock screen to `b7f7da6`.

The new interface is the intended Store version, **if this review confirms it**. The review can
be done in two independent parts: `1ff1b56..1e43b58` is the interface, `1e43b58..HEAD` the name.

## Part 2: the new name (`1e43b58..HEAD`)

In the programs (`android/app/src/main`, `android/core`, `windows/PocketMic.App`, `.Core`, `.Cli`)
nothing changed except:

- the name in texts, comments and in the names of a thread and two wake locks
- the button `Install the cable`, now `Open VB-Audio's website`, and its event `OpenCableWebsite`
- file names: `Duovaaz.exe`, `Duovaaz.Core.dll`, `duovaaz-cli.exe`, `Duovaaz.ico`
- comments that explain why some old names stay

To check it: replace Duovaaz by PocketMic in both versions and compare them. Only these lines remain.

Results on GitHub for `016da58`: all jobs pass (Windows 131 of 131, phone core 55, phone screens 22,
emulator 21 + 18 + 2 for the update, end-to-end 6 of 6, Store package installs and uninstalls,
certification kit without a required failure).

The update test failed at first (`89ddfdd`): the volume setting was 0 instead of 6. The app writes
this setting in the background, and the test process ended at once. The test now saves the pairing
last, which waits for the disk. The app was not changed.

| Question | Where |
|---|---|
| Can an update lose a pairing, a setting or the PC's identity? | docs/RENAMING.md lists the names that stay. `KeptPairingTest` updates the real old app on an emulator. `KeptNameTests` and `tests/branding/check.mjs` guard the names. **No test updates a real old Windows installation** |
| Can old and new versions still pair? | `pocketmic://pair` and the TLS name are unchanged. `fixtures` did not change |
| Can an old and a new program run at the same time on the PC? | The lock `Local\PocketMic.Receiver` is unchanged |
| Is the signing program safe? | `android/apk-sign`: refuses debug builds, never overwrites, reads the password from the console and never prints it |
| Can a debug APK still reach the public? | `.github/workflows/build.yml` now uploads only the unsigned release APK. The 40 older debug APKs were deleted from GitHub on 23 December 2026. The owner has all of them, with GitHub's checksums, and can hand them to the reviewer. The workflows on `main` and `fix/codex-audit` still upload one on every push until this branch is merged |
| Does any text promise a speaker or both directions? | Only README.md and docs/ROADMAP.md name them, as planned |

## Part 1: not changed by the new interface

Compare with `git diff 1ff1b56 1e43b58 -- <path>`; each of these is empty:

`android/core`, `protocol`, `tests/e2e`, `windows/PocketMic.Core`, and in the phone app
`AudioCapture.kt`, `PairingModel.kt`, `PairingStore.kt`, `BluetoothConnector.kt`.
No existing test was changed. `android/app/src/androidTest` only has new files.

`MicService.kt` changed only for the notification, as the owner asked: its look and texts, and
two more moments at which it is refreshed (the laptop's name is known, another app takes or
returns the microphone). One rule is new, also on the owner's request: the command Unmute is
ignored while the phone is locked. Mute, Stop and everything else are as before.

## For the audit of the backend: sound lost right after the start

**An open fault. It was first reported here as a single event, which was wrong.** The logs of all
28 finished end-to-end runs of this branch up to `65dbc0a` show four failures of the same kind:

| Commit | Scenario | Frames missing at the start (10 are allowed, one is 10 ms) |
|---|---|---|
| `11c3c5b` | 44.1 kHz | 21 |
| `9c349de` | 44.1 kHz | 17 |
| `21ac098` | 48 kHz | 37 |
| `5c21d1f` | mute and unmute | 18 |

Smaller losses of 1 to 9 frames passed in four more scenarios. `b77f19c` on `fix/codex-audit` dropped 4.

- The missing frames were dropped by the sender (`dropped` has the same number), because its queue
  holds 100 ms. So the "net" thread wrote nothing for up to about half a second after `ready`.
- It happens only at the first start of a scenario. Nothing was lost later in these runs.
- For `21ac098` the first round trip took 99 ms, later ones about 0.6 ms. The sender's own
  clock was up to 83 ms late.
- `android/core`, `android/sender-cli`, `windows/PocketMic.Core` and the test have not changed since
  `1ff1b56`, except for the new name in texts and a few comments.

Possible causes, **none proven**: several Java programs start at the same time on GitHub's machine;
the first message is slow because the code is loaded for the first time; the receiver opens its
output before it reads. The last two could also happen on a real phone. Then up to half a second
of the first words would be missing.

The limit and the code were not changed. Suggestion: measure the times between READY, the first
write and the first read, with one scenario alone and with all of them together.

## Where to look

| File | Question |
|---|---|
| `android/.../MainActivity.kt`, `RealBackend.kt` | Do the screens only show what `MicService` reports? Do Mute and Unmute send fixed values, never "the opposite"? |
| `android/.../LockActivity.kt` | Can the page be shown without a lock, a session or an open app? Can anything but its buttons be reached? Does every way of unlocking close it? |
| `UnmuteActivity.kt`, `LockActivity.unmute`, `ACTION_UNMUTE` in `MicService.kt` | Is there any way to unmute a locked phone without the PIN or finger? |
| `LockActivity.mayShowDetails`, the public version in `MicService.notification` | Can the laptop's name still appear if details are hidden? |
| `MicService.kt`, from `updateNotification` on | Is really only the notification different? |
| `android/.../ui/HomeStates.kt` | Is every sentence about the microphone true, also while starting and stopping? |
| `windows/PocketMic.App/MainForm.cs` | Is a saved output never replaced? Is a failed save rolled back? Does hiding the window end pairing and the test? |
| `windows/PocketMic.App/Ui/MainFacts.cs` | The only place that decides what the window says |
| `windows/PocketMic.App/Ui/Dialogs.cs` | Can Enter or Escape ever choose loudspeakers or forget a phone? |
| `MainForm.WatchForLoss`, `MainFacts.OutputInUse`, `MainForm.ResultOf` | They read texts of the core. Codes would be safer, see BACKEND_REQUIREMENTS.md |

`android/ui-preview` and `windows/PocketMic.Preview` contain the sample data. Neither is
part of an app: the Android app does not depend on the first, and the Windows app and the
Store package do not contain the second.

## To integrate after the review

1. Merge the audited `fix/codex-audit` first, then this branch.
2. Decide about the points in BACKEND_REQUIREMENTS.md. Numbers 1 to 3 make hidden screens
   possible. Number 3 changes the protocol, both programs, the fixtures and the tests.
3. Test on real devices with docs/PHYSICAL_TESTING.md, then with TalkBack and Narrator.

## Not decided by this branch

- The GitHub repository still has its old name. docs/RENAMING.md contains the assessment.
- No Android key exists, nothing is signed for real, nothing is published.
- The trademark check of the name is open.

## Decisions for the owner

1. Should "Disconnect phone" on Windows turn off the phone's microphone? Today it does.
2. Should Windows choose CABLE Input by itself on the first start? Today it does, if there is exactly one.
