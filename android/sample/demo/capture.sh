#!/usr/bin/env bash
set -euo pipefail
APP=com.example.vad.sample
FILES=/sdcard/Android/data/$APP/files
mkdir -p docs/images
adb install android/sample/build/outputs/apk/debug/sample-debug.apk
adb shell pm grant "$APP" android.permission.RECORD_AUDIO
adb shell am force-stop "$APP"
adb shell monkey -p "$APP" 1
sleep 3
adb exec-out screencap -p > docs/images/app-idle.png
adb push replay.wav "$FILES/replay.wav"
adb shell screenrecord --time-limit 40 /sdcard/app-demo.mp4 &
record_pid=$!
sleep 1
adb shell am start -n "$APP/.ReplayActivity"
sleep 5
adb exec-out screencap -p > docs/images/app-listening.png
sleep 20
wait "$record_pid"
adb pull /sdcard/app-demo.mp4 docs/images/app-demo.mp4
test -s docs/images/app-idle.png
test -s docs/images/app-listening.png
test -s docs/images/app-demo.mp4
