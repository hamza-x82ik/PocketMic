# Handoff for the review of the new interface

Branch `feature/native-ui`, based on `1ff1b56` (`fix/codex-audit`). Not merged. `main` is unchanged.

| Commit | Content |
|---|---|
| `2e44a05`, `1dcc41a`, `4bbb1b2`, `2fff6d9` | Design systems and the main screens |
| `b9c3131`, `aac3a29` | Windows animations and saving their steps |
| `ebf19e8`, `ac5502b`, `999df6b` | All phone screens, colour mixing, tests |
| `6a8a3f9`, `774a58d`, `229f9d0` | All Windows screens, connection with the receiver, corrections |
| `5eb5df8`, `8b7f7ff` | The card in the notification |
| `a5c9260` | PocketMic's own page on the lock screen |
| `9ae6974`, `e1cdff0`, `7d50590` | Corrections of the new lock-screen tests |
| `4547dfd` | Unmute on a locked phone needs the PIN or finger. Hidden details stay hidden |
| `cb35400` | Correct text if notifications are off |
| `77cc114` | Dark colour of the notification without details |
| `f9c47ff`, `9c349de`, `e564786`, `b7f7da6` | Tests for these points and corrections of the tests |

Tests and pictures belong to `229f9d0`, those of the lock screen to `b7f7da6`.

## Not changed

Compare with `git diff 1ff1b56 -- <path>`; each of these is empty:

`android/core`, `protocol`, `tests/e2e`, `windows/PocketMic.Core`, and in the phone app
`AudioCapture.kt`, `PairingModel.kt`, `PairingStore.kt`, `BluetoothConnector.kt`.
No existing test was changed. `android/app/src/androidTest` only has new files.

`MicService.kt` changed only for the notification, as the owner asked: its look and texts, and
two more moments at which it is refreshed (the laptop's name is known, another app takes or
returns the microphone). One rule is new, also on the owner's request: the command Unmute is
ignored while the phone is locked. Mute, Stop and everything else are as before.

## For the audit of the backend

The end-to-end test failed once, for `9c349de`: "44.1 kHz stream: 17 frames missing at the start".
10 are allowed. The sender had dropped 17 frames in its first second. It passed in the runs before
and after. Neither `android/core`, `android/sender-cli`, `windows/PocketMic.Core` nor the test has
changed since `1ff1b56`. A slow start on GitHub's machine is likely, but not proven. The limit was
not changed.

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

## Decisions for the owner

1. Should "Disconnect phone" on Windows turn off the phone's microphone? Today it does.
2. Should Windows choose CABLE Input by itself on the first start? Today it does, if there is exactly one.
