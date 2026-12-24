# The reviewer's own tests

Written by an independent reviewer for commit `ab9f324`. They showed that sound from a muted time
could be sent after Unmute. **Do not change these files.** They are here exactly as delivered, so
that everybody can repeat the proof.

| Files | Run |
|---|---|
| `core/` | with every `./gradlew :core:test` |
| `screens/` | with every `./gradlew :ui-preview:test`. Draws pictures, for people to look at |
| `measure/` | only on Windows: `./gradlew :sender-cli:installDist :core:test -Pmeasure --tests '*ColdAudit'` |
| `negative.mjs` | `node tests/independent/negative.mjs`. Prints what the sound rules accept |

`SHA256SUMS.txt` has their checksums.
