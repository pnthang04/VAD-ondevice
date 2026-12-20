#!/usr/bin/env bash
set -euo pipefail
apk=${1:?APK path required}
aapt="$ANDROID_HOME/build-tools/34.0.0/aapt"
status=0
permissions=$("$aapt" dump permissions "$apk")
printf '%s\n' "$permissions"
if ! grep -Fq "'android.permission.RECORD_AUDIO'" <<< "$permissions"; then
    echo "::error::Missing RECORD_AUDIO in $apk"
    status=1
fi
for permission in android.permission.INTERNET android.permission.ACCESS_NETWORK_STATE; do
    if grep -Fq "'$permission'" <<< "$permissions"; then
        echo "::error::Unexpected $permission in $apk"
        status=1
    fi
done
manifest=$("$aapt" dump xmltree "$apk" AndroidManifest.xml)
if grep -Fq 'ai.onnxruntime.TelemetryInitializer' <<< "$manifest"; then
    echo "::error::Unexpected ORT telemetry provider in $apk"
    status=1
fi
exit "$status"
