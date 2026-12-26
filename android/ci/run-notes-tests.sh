#!/usr/bin/env bash
# Installs the APKs that the build job produced and runs the notes tests on the emulator.
set -euo pipefail
cd "$(dirname "$0")/.."
source ci/emulator-checks.sh

api=${1:?Expected Android API level}
apks=${2:?Expected the APK folder}
seconds=${3:-20} # Length of the recording that is interrupted.
report=build/reports/notes-instrumentation.log
mkdir -p build/reports
finish() {
    local status=$?
    timeout 20s adb logcat -d -v raw -s VoiceNotes:I > build/reports/notes-benchmark.log || true
    for screen in list note; do
        timeout 20s adb exec-out run-as io.github.pnthang04.vad.notes cat "files/screens/$screen.png" \
            > "build/reports/notes-$screen.png" || true
    done
    if [ "$status" -ne 0 ]; then
        collect_emulator_failure build/reports/notes-logcat.txt
        python3 ci/run-checked.py --report "$report" 'Notes instrumentation'
        python3 ci/run-checked.py --report build/reports/notes-logcat.txt 'Notes logcat'
    fi
    exit "$status"
}
trap finish EXIT
check_emulator "$api"
adb install --no-streaming -r "$apks/notes-x86_64-debug.apk"
adb install --no-streaming -r -t "$apks/notes-debug-androidTest.apk"
package=io.github.pnthang04.vad.notes
runner=$package.test/androidx.test.runner.AndroidJUnitRunner
adb shell am instrument -w -r -e notClass "$package.InterruptedRecordingTest" "$runner" | tee "$report"
python3 ci/check-instrumentation.py "$report" build/reports/notes-device-tests.xml

# The first process ends itself in the middle of a recording, so its report says that it crashed.
report=build/reports/notes-interrupted.log
adb shell am instrument -w -e seconds "$seconds" -e class "$package.InterruptedRecordingTest#record" "$runner" || true
adb shell am instrument -w -r -e class "$package.InterruptedRecordingTest#recover" "$runner" | tee "$report"
python3 ci/check-instrumentation.py "$report" build/reports/notes-interrupted.xml
