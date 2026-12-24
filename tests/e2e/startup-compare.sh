#!/usr/bin/env bash
# Compares the phone's code of several commits. All of them run in turn on the same machine, six
# starts at a time, so a slow machine is slow for all. It changes source files: use a fresh checkout
# with the whole history. Build the receiver first (dotnet build PocketMic.Cli -c Release).
# Usage: bash tests/e2e/startup-compare.sh FOLDER ROUNDS SEED COMMIT COMMIT...
set -euo pipefail
cd "$(dirname "$0")/../.."
[ -z "$(git status --porcelain)" ] || { echo "There are changes that are not committed."; exit 1; }
out=$1 rounds=$2 seed=$3
shift 3
commits=("$@")
sources="android/core/src/main android/sender-cli/src"

for c in "${commits[@]}"; do
  git checkout -q "$c" -- $sources
  (cd android && ./gradlew :sender-cli:installDist -q)
  mkdir -p "$out/builds"
  cp -r android/sender-cli/build/install/sender-cli "$out/builds/$c"
done
git checkout -q HEAD -- $sources
(cd android && ./gradlew --stop > /dev/null)

n=${#commits[@]}
for ((r = 0; r < rounds; r++)); do
  for ((k = 0; k < n; k++)); do
    c=${commits[$(((r + k + seed) % n))]}
    STARTUP_ARMS=six STARTUP_SENDER="$out/builds/$c" node tests/e2e/startup.mjs "$out/$c-$r" 2 $((seed * 100 + r)) | grep -v "^six" || true
  done
done
rm -rf "$out/builds"
