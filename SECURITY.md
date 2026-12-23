# Security

## Reporting

Please report vulnerabilities privately through *Security > Report a
vulnerability* on the GitHub page of this project, not in a public issue.
Only the newest version is supported.

## Design

- The microphone starts only when the user presses Start. Android shows a
  notification with a Stop button the whole time.
- Sound is encrypted with TLS 1.2 or newer and goes only to the paired PC. It is
  never stored and never sent to a server.
- The phone accepts only the certificate it saw during pairing.
- Pairing must be opened on the PC. QR tokens have 128 random bits, work once and
  expire after 5 minutes. The 6-digit code expires after 2 minutes, and five wrong
  attempts close pairing.
- The PC stores a hash of the phone's credential. Its private key is encrypted
  with Windows DPAPI. The phone encrypts its credential with the Android Keystore.
- *Forget phone* on the PC revokes access at once, also for a phone that is just
  connecting. If the pairing file cannot be deleted, a second file marks it as
  revoked. If that fails too, PocketMic says that a restart could undo it.
- The receiver ignores connections from public internet addresses.
- Logs contain no sound, codes, tokens or credentials.

## Limits

- Anyone who can run programs as your Windows user can read your sound and settings.
- With manual pairing, you must really compare the fingerprint.
- Someone on your network can disturb the connection, but not listen to it.
