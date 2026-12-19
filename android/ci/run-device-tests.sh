#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."

adb logcat -c
status=0
gradle --no-daemon :vad:connectedDebugAndroidTest || status=$?
benchmark=$(adb logcat -d -v raw -s 'VadSdkBenchmark:I' '*:S' | grep '^VAD_BENCHMARK ' || true)
if [ -n "$benchmark" ]; then
    while IFS= read -r line; do
        printf '::notice::Android API 35 x86_64 emulator: %s\n' "$line"
    done <<< "$benchmark"
elif [ "$status" -eq 0 ]; then
    echo '::error::No VAD benchmark measurements found in emulator logcat'
    status=1
fi
gradle --no-daemon :sample:connectedDebugAndroidTest || status=$?
exit "$status"
