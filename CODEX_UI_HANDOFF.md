# Handoff for the review of the new interface

Branch `feature/native-ui`, based on `1ff1b56` (`fix/codex-audit`). Not merged. `main` is unchanged.

| Commit | Content |
|---|---|
| `2e44a05`, `1dcc41a`, `4bbb1b2`, `2fff6d9` | Design systems and the main screens |
| `b9c3131`, `aac3a29` | Windows animations and saving their steps |
| `ebf19e8`, `ac5502b`, `999df6b` | All phone screens, colour mixing, tests |
| `6a8a3f9`, `774a58d`, `229f9d0` | All Windows screens, connection with the receiver, corrections |

Tests and pictures belong to `229f9d0`. Later commits change only documents.

## Not changed

Compare with `git diff 1ff1b56 -- <path>`; each of these is empty:

`android/core`, `android/app/src/androidTest`, `protocol`, `tests/e2e`, `windows/PocketMic.Core`,
and in the phone app `MicService.kt`, `AudioCapture.kt`, `PairingModel.kt`, `PairingStore.kt`,
`BluetoothConnector.kt`. No existing test was changed.

## Where to look

| File | Question |
|---|---|
| `android/.../MainActivity.kt`, `RealBackend.kt` | Do the screens only show what `MicService` reports? Do Mute and Unmute send fixed values, never "the opposite"? |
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
