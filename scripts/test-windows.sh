#!/usr/bin/env bash
# Builds the Windows tests once, then runs the test classes in parallel.
cd "$(dirname "$0")/../windows" || exit 1
[ -d ../.tools/dotnet ] && export DOTNET_ROOT="$(cd ../.tools/dotnet && pwd)" PATH="$(cd ../.tools/dotnet && pwd):$PATH"
# The last one: dotnet must not create a development certificate for websites on this computer.
export DOTNET_CLI_TELEMETRY_OPTOUT=1 DOTNET_NOLOGO=1 DOTNET_GENERATE_ASPNET_CERTIFICATE=false
dotnet build PocketMic.Tests -c Release -v q 2>&1 | grep -E 'error|warn' | sort -u | head -30
[ "${PIPESTATUS[0]}" = 0 ] || exit 1
exe=$(find PocketMic.Tests/bin/Release -name PocketMic.Tests.exe | head -1)
tmp=$(mktemp -d); pids=(); names=()
# The test file names its own classes. If Windows blocks it, that is respected: nothing else is started.
"$exe" -list classes > "$tmp/classes" 2>&1
classes=$(grep -oE '\.Tests\.\w+Tests\b' "$tmp/classes" | cut -d. -f3 | sort -u)
if grep -q 0x800711C7 "$tmp/classes"; then
  echo "NOT TESTED: Smart App Control blocked the test files. This says nothing about the code."
  echo "Run the tests on GitHub Actions instead. See docs/SIGNING.md."
  rm -rf "$tmp"; exit 1
elif [ -z "$classes" ]; then
  head -20 "$tmp/classes"; echo "The test file did not name any class."; rm -rf "$tmp"; exit 1
fi
for c in $classes; do
  timeout 60 "$exe" -class "PocketMic.Tests.$c" > "$tmp/$c" 2>&1 & pids+=($!); names+=("$c")
done
failed=0
for i in "${!pids[@]}"; do
  wait "${pids[$i]}" && r=ok || { r="FAILED ($?)"; failed=1; }
  echo "${names[$i]}: $r $(grep -o 'Total:.*' "$tmp/${names[$i]}")" | tee -a "$tmp/summary.txt"
  [ "$r" = ok ] || grep -A6 'FAIL' "$tmp/${names[$i]}" | head -60
done
node ../tests/tools/check-results.mjs windows "$(cygpath -w "$tmp/summary.txt")" || failed=1
rm -rf "$tmp"; exit $failed
