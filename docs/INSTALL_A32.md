# Installing the test app on a Samsung Galaxy A32

For Android 13. You need the phone, its USB cable and the laptop. No programming knowledge
is needed. Menu names on Samsung phones can differ a little.

This is a **test app**. It passed the automatic tests on an emulator, but nobody has tried it
on a real phone yet.

| | |
|---|---|
| File | `Duovaaz-test-COMMIT.apk`, given to you privately. It is not offered for download |
| Built from | the commit in its name, branch `feature/native-ui` |
| SHA-256 | in the file `SHA256SUMS.txt` beside it |

## Before you start

- **You cannot update an older test app with this file,** also not one that is
  still called PocketMic. Each one is signed with a different key, so Android refuses. You have to uninstall the old one first (step 3).
  That deletes its pairing and its settings on the phone.
- If your old app works and you need it soon, wait with this test.
- Do not switch off Play Protect or any other protection. The test does not need it.

## 1. Check the file (optional, 1 minute)

This shows that the file is complete and unchanged. In the folder with the APK, click into the
address bar of the Explorer window, type `powershell` and press Enter. Then type:

```powershell
(Get-FileHash .\Duovaaz-test-*.apk).Hash.ToLower()
```

The answer must be exactly the one in `SHA256SUMS.txt`. If not, do not install the file.

## 2. Copy it to the phone

1. Connect the phone with the cable and unlock it.
2. If the phone asks, tap **Allow**. Otherwise open the USB notification and choose
   **Transferring files**.
3. On the laptop, open **This PC**, your phone, **Internal storage**, **Download**.
4. Copy the APK file into it. Then you can unplug the cable.

## 3. Remove the old app, if there is one

1. Hold your finger on the icon (Duovaaz, or its old name PocketMic) and tap **Uninstall**, then **OK**.
2. If a PC was paired with it, open the program on that PC and choose **Forget phone**.

## 4. Install

1. On the phone, open **My Files**, then **Downloads**, and tap the APK file.
2. The phone says that My Files may not install unknown apps. Tap **Settings**, switch on
   **Allow from this source**, and go back.
3. Tap **Install**, then **Open**.
4. **Take the permission away again:** Settings, **Security and privacy**,
   **Install unknown apps**, **My Files**, off.

| You see | Do this |
|---|---|
| Play Protect offers to scan the app | Let it scan. |
| Play Protect says the app is harmful or blocks it | Stop. Take a photo. Do not switch Play Protect off. |
| "App not installed" or a conflict with an existing app | The older app is still there. Do step 3 first. |
| "There was a problem parsing the package" | The file is damaged. Copy it again and do step 1. |

## 5. First look

Duovaaz opens with "Use this phone as your laptop's microphone". The app does not ask for
anything yet. It asks for the camera when you scan the code, and for the microphone and
notifications when you tap **Start** the first time.

Go on with the [checklist](A32_CHECKLIST.md). It starts with a part that needs only the phone.

## Removing the test app

Hold your finger on the icon, tap **Uninstall**. This also deletes the pairing and its key.
Delete the APK file from **Downloads** too.
