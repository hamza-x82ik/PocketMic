# How the phone app will be distributed

Checked on 23 December 2026. **Nothing has been published and no key exists yet.**

## The plan in short

- The app comes as an APK file from this repository's **GitHub Releases**.
- Every release is signed with **one permanent key** that only the owner has.
- **Debug APKs are never published.** Any program on a connected PC can look into them, and
  each one has a different key. GitHub Actions now offers only an *unsigned* release APK, which no
  phone installs before the owner has signed it.

## Once: create the key

The owner does this alone. Nobody else, including an AI assistant, should see the file or the
password. The program `keytool` belongs to every Java installation (JDK).

1. Create the key **outside** this folder. The command asks for a password. Use a long one from
   a password manager.

   ```powershell
   keytool -genkeypair -storetype PKCS12 -keystore "$HOME\duovaaz-release.jks" -alias duovaaz -keyalg EC -groupname secp256r1 -validity 10000 -dname "CN=Duovaaz"
   ```

2. Keep two copies of the file in different places, for example on two USB sticks. Keep the
   password separately. **A lost key cannot be replaced:** every user would have to uninstall the
   app and pair again.
3. Never put it into this repository, GitHub, a chat or an unprotected cloud folder. Git ignores
   `*.jks`, but that is only a safety net.

## For every release

1. In `android/app/build.gradle.kts`, raise `versionCode` by one and set `versionName`. Android
   refuses a lower `versionCode`. Update CHANGELOG.md.
2. Wait until all tests on GitHub pass for this commit. Download `Duovaaz-android-unsigned` from
   the same run and unpack it.
3. Build the signing program once, then sign on your own computer. It asks for the password,
   refuses debug builds and shows the key's fingerprint and the file's checksum.

   ```powershell
   cd android
   .\gradlew.bat :apk-sign:installDist
   .\apk-sign\build\install\apk-sign\bin\apk-sign.bat sign "C:\path\app-release-unsigned.apk" "C:\path\Duovaaz-0.1.0.apk" "$HOME\duovaaz-release.jks"
   ```

4. Compare the fingerprint with the one from the last release. It must be the same.
5. Install the file on your own phone **over** the previous version. The paired laptop must still
   be there. Then do the short tests in [PHYSICAL_TESTING.md](PHYSICAL_TESTING.md).
6. On GitHub, create a *draft* release with the tag `v0.1.0`. Attach only the signed APK and a
   text file with its checksum, and write the key's fingerprint into the text. Mark it as a
   *pre-release* until the app has proved itself. Check the draft, then publish it.

Whoever has the Android SDK can also let Gradle sign: `android/signing.properties` with
`storeFile`, `storePassword`, `keyAlias` and `keyPassword`. The file is ignored by Git, but the
password is then on the disk in plain text. The way above avoids that.

## The first installation

The test apps so far have throwaway keys. Android refuses the first real release over them:
uninstall the old one, install the new one, pair again. This happens once. After that, updates
keep the pairing. The build job checks this on an emulator with a pretend key.

## Google's new rule for apps from outside Google Play

[Google requires][guides] that apps on normal Android phones come from a registered developer.

| When | What |
|---|---|
| Since 30 September 2026 | Only in Brazil, Indonesia, Singapore and Thailand, and only for certain app stores. A direct download [is not affected][faq] |
| "In 2027" | Worldwide, for all apps, also direct downloads. Google names no exact day and no order of countries |

| Way | Cost | Identity check | Reach |
|---|---|---|---|
| No registration | Free | No | Works today. From 2027 the user first has to go through Google's *advanced flow* |
| [Limited distribution][limited] | Free | No ID. A Google account with two-step sign-in and a payments profile with name and address | Up to 50 devices, each one invited |
| Full distribution | 25 US dollars | Yes | Everybody |

**Recommendation:** start with GitHub Releases without registration. This is enough for the first
testers and for Microsoft's testers. Decide about full distribution before the app is offered to
everybody, at the latest when Google names the date for Pakistan. The registration needs the
permanent key, so do not lose it. A limited account can later become a full one.

## The app's internal ID

The ID is `io.github.hamzax82ik.pocketmic`. Users hardly ever see it. It stays, because with a
new one Android would treat Duovaaz as a different app and the pairing would be lost.
**After the first public release it can never change.** If the owner wants the new name there
too, the time is before that release, because then everybody has to install and pair again anyway.

[guides]: https://developer.android.com/developer-verification/guides
[faq]: https://developer.android.com/developer-verification/guides/faq
[limited]: https://developer.android.com/developer-verification/guides/limited-distribution
