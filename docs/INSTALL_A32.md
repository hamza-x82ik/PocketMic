# Installing the test app on a Samsung Galaxy A32

> **Pattern.** The copy beside the APK shows the real values instead of the words in capital
> letters. `tests/tools/candidate.mjs` fills them in and checks them.

For Android 13. You need the phone, its USB cable and the laptop. No programming knowledge
is needed. Menu names on Samsung phones can differ a little.

This is a **test app**. It passed the automatic tests on an emulator, but nobody has tried it
on a real phone yet.

| | |
|---|---|
| File | `Duovaaz-test-COMMIT.apk`, given to you privately. It is not offered for download. Do not pass it on |
| Built from | commit `COMMIT`, by GitHub. Signed on the owner's laptop with a test key |
| SHA-256 | `CHECKSUM` |
| Test key | `KEYPRINT` |
| For the PC | `Duovaaz-windows-x64-unsigned.zip` from the same folder. Always use the two together |

## Before you start

- **Is an older test app on the phone?** Android installs a new one over it only if both were signed
  with the same key. The key belongs to the file, so look at the file of the *old* app:

  | Old file | Same test key? | What to do |
  |---|---|---|
  | `016da58` or `ab9f324` in its name | Yes | Skip step 3 and install over it. Pairing and settings should stay. This was tested on an emulator with other builds, not on a real phone |
  | Any other name, or the app is still called PocketMic | No | Android refuses. Do step 3 first. **That deletes the pairing and the settings** |
  | You do not know | | Try step 4. If Android refuses, nothing is lost or changed. Then do step 3 |

- Do not uninstall "to be safe". It is the only step here that deletes something.
- If your old app works and you need it soon, wait with this test.
- Do not switch off Play Protect or any other protection. The test does not need it.

## 1. Check the file (optional, 1 minute)

This shows that the file is complete and unchanged. In the folder with the APK, click into the
address bar of the Explorer window, type `powershell` and press Enter. Then type:

```powershell
(Get-FileHash .\Duovaaz-test-COMMIT.apk).Hash.ToLower()
```

The answer must be exactly this. If not, do not install the file.

```
CHECKSUM
```

## 2. Copy it to the phone

1. Connect the phone with the cable and unlock it.
2. If the phone asks, tap **Allow**. Otherwise open the USB notification and choose
   **Transferring files**.
3. On the laptop, open **This PC**, your phone, **Internal storage**, **Download**.
4. Copy the APK file into it. Then you can unplug the cable.

## 3. Only if Android refuses: remove the old app

- [ ] I understand: this deletes the paired laptop and all settings of Duovaaz on this phone.
      Nobody can bring them back. I have to pair again afterwards.

Only if you can tick this box:

1. Hold your finger on the icon (Duovaaz, or its old name PocketMic) and tap **Uninstall**, then **OK**.
2. If a PC was paired with it, open the program on that PC and choose **Forget phone**.

## 4. Install

1. On the phone, open **My Files**, then **Downloads**, and tap the APK file.
2. The phone says that My Files may not install unknown apps. Tap **Settings**, switch on
   **Allow from this source**, and go back.
3. Tap **Install** (or **Update**), then **Open**.
4. **Take the permission away again:** Settings, **Security and privacy**,
   **Install unknown apps**, **My Files**, off.

| You see | Do this |
|---|---|
| Play Protect offers to scan the app | Let it scan. |
| Play Protect says the app is harmful or blocks it | Stop. Take a photo. Do not switch Play Protect off. |
| "App not installed" or a conflict with an existing app | The older app has another key. Nothing was changed. Read "Before you start" and step 3. |
| "There was a problem parsing the package" | The file is damaged. Copy it again and do step 1. |

## 5. First look

To see which version is installed, open Settings, **Apps**, **Duovaaz** and scroll to the end:
`0.1.0+COMMIT`.

After a new installation, Duovaaz opens with "Use this phone as your laptop's microphone". The app does not ask for
anything yet. It asks for the camera when you scan the code, and for the microphone and
notifications when you tap **Start** the first time.

Go on with the [checklist](A32_CHECKLIST.md). It starts with a part that needs only the phone.

## Removing the test app

Hold your finger on the icon, tap **Uninstall**. This also deletes the pairing and its key.
Delete the APK file from **Downloads** too.
