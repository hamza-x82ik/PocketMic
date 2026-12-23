# From PocketMic to Duovaaz

23 December 2026. The owner chose the name and found no obvious app or company with exactly this
name. A formal trademark check is still open. The licence, the copyright and the history of the
repository are unchanged.

## What changed

Everything people see: both apps, notifications, the lock-screen page, the console program, the
files `Duovaaz.exe`, `Duovaaz.Core.dll` and `duovaaz-cli.exe`, the Store package, the downloads
from GitHub and the documents. The design and the logo are the same.

## What keeps the old name, and why

| Name | If it changed |
|---|---|
| Android ID `io.github.hamzax82ik.pocketmic` | Android would install a second app without the pairing |
| Phone storage `pocketmic` and key `pocketmic-credential` | The paired laptop would be forgotten |
| PC folder `%LOCALAPPDATA%\PocketMic` | The paired phone, the PC's identity and all settings would be lost |
| `CN=PocketMic Receiver` in the PC's certificate | Nothing visible would improve. Existing certificates have it anyway |
| `pocketmic://pair` in the QR code, `pocketmic` as name inside the connection | Old and new versions could not pair. It belongs to protocol 1 |
| Lock `Local\PocketMic.Receiver` | An old and a new version could run at the same time and disturb each other |
| `POCKETMIC_DATA`, folders and names in the code | Only developers see them. Changing them would hide real changes from the reviewers |

`tests/branding/check.mjs` fails if the old name appears anywhere else, or if one of the names
that protect data disappears. GitHub runs it on every push.

## For somebody who already used PocketMic

- **PC:** quit the old version, delete `PocketMic.exe`, start `Duovaaz.exe`. The pairing stays.
  Windows Firewall asks once more, because it knows programs by their file. Delete the old rule.
- **Phone:** an update keeps the pairing if both versions have the same key. Test apps from GitHub
  do not: uninstall first, then pair again.
- Old and new versions understand each other. The protocol did not change.

## Renaming the repository

**Not done.** This is the assessment for the owner.

| Part | Effect |
|---|---|
| Web links, issues, stars, `git clone`, `fetch` and `push` | [GitHub redirects][rename] them to the new name |
| The redirect | Works **until somebody creates a new repository called PocketMic in this account**. So never do that |
| GitHub Actions | They continue. No other project uses an action from here, which would be the one thing that breaks |
| Website, webhooks, secrets, environments, protection rules, releases, packages | There are none, so nothing can break |
| Badges | There are none |
| Commits, branches, the tag, licence, old build logs | Unchanged |
| Local copies | Continue through the redirect. One command corrects the address. Both folders of the owner share it |
| Links in the documents | Three files contain the old address. See step 3 |
| Privacy policy in the Store form | Would be redirected, but the form should contain the final address |
| The name | `hamza-x82ik/Duovaaz` was free on 23 December 2026 |

**Risk: low, and it can be undone** by renaming it back. **Best moment:** after the reviewed
branches are merged, and before the first release, the Store registration and the first
published link. A reviewer who is working on a branch right now is then not disturbed.

Steps, when the owner decides:

1. On GitHub: *Settings, General, Repository name*, enter `Duovaaz`, **Rename**.
2. In the project folder on the PC:

   ```powershell
   git remote set-url origin https://github.com/hamza-x82ik/Duovaaz.git
   ```

3. Correct the links on a branch (Git Bash). Before step 1 they would lead nowhere.

   ```bash
   sed -i 's#hamza-x82ik/PocketMic#hamza-x82ik/Duovaaz#g' README.md docs/PRIVACY.md docs/STORE_SUBMISSION.md
   ```

   Then remove the line with "until the repository is renamed" from `tests/branding/check.mjs`
   and run it. It finds every link that was missed.
4. Open the old address in a browser and check that it leads to the new one. Push the branch and
   check that all tests pass.

The folders on the owner's PC can keep their names. Git does not care, and moving them would
break the link between the two working folders.

[rename]: https://docs.github.com/en/repositories/creating-and-managing-repositories/renaming-a-repository
