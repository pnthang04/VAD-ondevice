#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
source ci/emulator-checks.sh

mkdir -p vad/build sample/build build/reports
logs=build/reports/device-logcat.txt
logger_pid=""
# Save diagnostics before the emulator action shuts down the device.
finish() {
    local status=$?
    if [ -n "$logger_pid" ]; then
        kill "$logger_pid" 2>/dev/null || true
        wait "$logger_pid" 2>/dev/null || true
    fi
    if [ "$status" -ne 0 ]; then
        collect_emulator_failure "$logs"
        python3 ci/run-checked.py --report "$logs" 'Device test logcat'
    fi
    exit "$status"
}
trap finish EXIT
check_emulator "${1:?Expected Android API level}"
api=$1

adb logcat -b main -b system -b crash -v threadtime \
    AndroidRuntime:E RealtimeVad:V VadSdkBenchmark:I TestRunner:I '*:S' > "$logs" 2>&1 &
logger_pid=$!

# The actual tests persist metrics via UiAutomation, independent of the logcat
# format, buffer capacity and lifetime of the Gradle/adb logcat collector.
rm -f vad/build/vad-benchmark.log vad/build/vad-benchmark.b64
adb shell rm -f /data/local/tmp/vad-benchmark.b64
adb push ci/write-benchmark.sh /data/local/tmp/vad-benchmark-write.sh

run_suite() {
    local module=$1 runner=$2
    shift 2
    if [ "$api" = 24 ]; then
        # These are standalone APKs. Avoid ddmlib's streamed split session,
        # which fails during install-write on the API 24 image.
        if [ "$module" = sample ]; then
            adb install --no-streaming -r sample/build/outputs/apk/debug/sample-debug.apk || return $?
        fi
        adb install --no-streaming -r -t "$module/build/outputs/apk/androidTest/debug/$module-debug-androidTest.apk" || return $?
        local report="build/reports/$module-api24-instrumentation.log"
        adb shell am instrument -w -r "$@" "$runner" | tee "$report" || return $?
        python3 ci/check-instrumentation.py "$report" \
            "$module/build/outputs/androidTest-results/connected/TEST-api24.xml"
    elif [ "$module" = vad ]; then
        gradle --no-daemon --console=plain -PvadBenchmarkEvidence=true :vad:connectedDebugAndroidTest
    else
        gradle --no-daemon --console=plain :sample:connectedDebugAndroidTest
    fi
}

status=0
run_suite vad io.github.pnthang04.vad.test/androidx.test.runner.AndroidJUnitRunner \
    -e vadBenchmarkEvidence true || status=$?
if [ "$status" -ne 0 ]; then
    echo "::notice::Library instrumentation failed before benchmark validation"
elif adb pull /data/local/tmp/vad-benchmark.b64 vad/build/vad-benchmark.b64; then
    VAD_EMULATOR_API="$api" python3 ci/run-checked.py build/reports/benchmark-device-ci.log \
        python3 ci/check-quality.py benchmark || status=$?
else
    echo '::error::Cannot retrieve benchmark evidence from the emulator'
    status=1
fi
run_suite sample io.github.pnthang04.vad.sample.test/androidx.test.runner.AndroidJUnitRunner || status=$?
exit "$status"
