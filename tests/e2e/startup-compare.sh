#!/usr/bin/env bash
# Compares builds of the phone's program that differ in one thing each. All of them run in turn on the
# same machine, six starts at a time, so a slow machine is slow for all. It changes source files:
# use a fresh checkout with the whole history. Build the receiver first (dotnet build PocketMic.Cli -c Release).
# Usage: bash tests/e2e/startup-compare.sh FOLDER ROUNDS SEED
set -euo pipefail
cd "$(dirname "$0")/../.."
[ -z "$(git status --porcelain)" ] || { echo "There are changes that are not committed."; exit 1; }
out=$1 rounds=$2 seed=$3
sources="android/core/src/main android/sender-cli/src"
session=android/core/src/main/kotlin/io/github/hamzax82ik/pocketmic/core/MicSession.kt
program=android/sender-cli/src/main/kotlin/Main.kt

build() {
  (cd android && ./gradlew :sender-cli:installDist -q)
  mkdir -p "$out/builds"
  cp -r android/sender-cli/build/install/sender-cli "$out/builds/$1"
  git diff HEAD -- $sources > "$out/$1.diff"
  git checkout -q HEAD -- $sources
}
without() { grep -q "$2" "$1"; sed -i "s/$2//" "$1"; }

build all                                                        # everything as it is
without $program "Thread.currentThread().priority = Thread.MAX_PRIORITY"
build session-priority                                           # only the sending thread goes first
without $program "Thread.currentThread().priority = Thread.MAX_PRIORITY"
without $session ", priority = Thread.MAX_PRIORITY"
build no-priority                                                # practising and printing apart, no priority
git checkout -q 34e6fdc -- $sources
build before                                                     # the first measurement
(cd android && ./gradlew --stop > /dev/null)

variants=(before no-priority session-priority all)
for ((r = 0; r < rounds; r++)); do
  for ((k = 0; k < 4; k++)); do
    v=${variants[$(((r + k + seed) % 4))]}
    STARTUP_ARMS=six STARTUP_SENDER="$out/builds/$v" node tests/e2e/startup.mjs "$out/$v-$r" 2 $((seed * 100 + r)) | grep -v "^six" || true
  done
done
rm -rf "$out/builds"
