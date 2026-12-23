# What the new interface needs from the backend

Checked against commit 1ff1b56. Nothing in this list has been changed or built. Until a
point is done, the real app hides the feature. It only exists in the previews.

## Needed for a designed feature

| # | Design | What exists in 1ff1b56 | What is missing |
|---|---|---|---|
| 1 | Phone, "Stopping" until the microphone is really off | `MicService` reports `Stopped` at once and corrects it after up to 3 seconds if Android has not released the microphone | A fact such as `captureActive`, true from opening until the confirmed release |
| 2 | Phone, "Stops trying in 0:43" | `MicSession` has a private deadline. `Reconnecting` only carries a reason | The deadline inside `Connecting` and `Reconnecting` |
| 3 | Phone, "No output" while live | Windows only checks its output when a phone connects | A new message from Windows to the phone, on connect and on every change. This changes `protocol/v1.md`, both programs, the fixtures and the tests |

## Would make the interface more exact

| # | Where | Today | Better |
|---|---|---|---|
| 4 | Windows, "Connection lost" | `LastDisconnectReason` is free text without a time | A typed reason and the time of the disconnect |
| 5 | Phone, reasons for "Stopped" | Problems found by `MicService` have a text but no code | A code for each: permission, busy microphone, not released |
| 6 | Windows, "From phone" level | `TakeLevel` measures after the volume boost. The interface calculates back to the value before it. This is exact until the limiter is far overdriven | A second measuring point before the boost |

| 7 | Windows, "Audio output in use" | The interface looks for the word "exclusively" in the text of the problem | A code for each kind of output problem |
| 8 | Windows, result of the path test | The interface looks for "Nothing was recorded" at the start of the text | A code for each result |
| 9 | Windows, "Restart Windows to finish" | Nobody knows whether the cable needs a restart. The app only names it as a possible step | A reliable sign, for example the driver is installed but its device is missing |

## In the design, but not needed

- **Separate Mute and Unmute commands:** they exist (`MicService.setMuted(context, true or false)`).
- **Cancel the path test:** `RoutingTest.RunAsync` already accepts a cancellation token.
- **"The phone was not removed":** `ForgetDevice` already returns whether it worked.
- **"Pairing not saved, but usable for now":** cannot happen. The phone reports a pairing that it could not store as failed.
- **Phone ends when Windows disconnects:** already works. The phone stops and does not come back by itself.

## Decisions for the owner

Both work as before. The new interface does not change them.

1. Should "Disconnect phone" on Windows turn off the phone's microphone? Today it does.
2. Should Windows choose CABLE Input by itself on the first start? Today it does, if there is exactly one.
