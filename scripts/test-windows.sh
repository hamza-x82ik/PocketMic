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
# The test file names its own classes. If Windows blocks it, the names come from the source code, so
# that every class is still reported below.
classes=$("$exe" -list classes 2>/dev/null | grep -oE 'PocketMic\.Tests\.\w+' | cut -d. -f3 | sort -u)
[ -n "$classes" ] || classes=$(grep -hoE 'class [A-Za-z]+Tests\b' PocketMic.Tests/*.cs | cut -d' ' -f2 | sort -u)
for c in $classes; do
  timeout 60 "$exe" -class "PocketMic.Tests.$c" > "$tmp/$c" 2>&1 & pids+=($!); names+=("$c")
done
failed=0
for i in "${!pids[@]}"; do
  wait "${pids[$i]}" && r=ok || { r="FAILED ($?)"; failed=1; }
  echo "${names[$i]}: $r $(grep -o 'Total:.*' "$tmp/${names[$i]}")" | tee -a "$tmp/summary.txt"
  [ "$r" = ok ] || grep -q 0x800711C7 "$tmp/${names[$i]}" || grep -A6 'FAIL' "$tmp/${names[$i]}" | head -60
done
if grep -qs 0x800711C7 "$tmp"/*; then
  echo "NOT TESTED: Smart App Control blocked the test files. This says nothing about the code."
  echo "Run the tests on GitHub Actions instead. See docs/SIGNING.md."
else
  node ../tests/tools/check-results.mjs windows "$(cygpath -w "$tmp/summary.txt")" || failed=1
fi
rm -rf "$tmp"; exit $failed
