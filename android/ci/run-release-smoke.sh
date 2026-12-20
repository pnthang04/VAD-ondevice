#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
source ci/emulator-checks.sh
mkdir -p sample/build build/reports
finish() {
    local status=$?
    if [ "$status" -ne 0 ]; then
        collect_emulator_failure build/reports/release-logcat.txt
        python3 ci/run-checked.py --report build/reports/release-logcat.txt 'Release smoke logcat'
    fi
    exit "$status"
}
trap finish EXIT
check_emulator "${1:?Expected Android API level}"

# Install only the actual ABI release APK and the independent test harness.
adb install --no-streaming -r sample/build/outputs/apk/release/sample-x86_64-release.apk
adb install --no-streaming -r -t release-smoke/build/outputs/apk/debug/release-smoke-debug.apk
adb shell am instrument -w -r -e class io.github.pnthang04.vad.sample.ReleaseSmokeTest \
    io.github.pnthang04.vad.sample.smoke/androidx.test.runner.AndroidJUnitRunner | tee sample/build/release-smoke.txt
# am instrument can return exit 0 even for failed or missing tests.
if ! grep -Eq '^OK \(1 test\)' sample/build/release-smoke.txt || \
   ! grep -Eq '^INSTRUMENTATION_CODE: -1[[:space:]]*$' sample/build/release-smoke.txt || \
   grep -Eq 'FAILURES!!!|INSTRUMENTATION_FAILED|INSTRUMENTATION_STATUS_CODE: -[1-4]|INSTRUMENTATION_CODE: 0' sample/build/release-smoke.txt; then
    python3 ci/run-checked.py --report sample/build/release-smoke.txt 'Release smoke did not pass exactly one test'
    exit 1
fi
