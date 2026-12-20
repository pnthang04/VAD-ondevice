# Shared by the CI scripts after the emulator action reports boot completion.
check_emulator() {
    local api abi attempt
    api=$(timeout 10s adb shell getprop ro.build.version.sdk | tr -d '\r')
    abi=$(timeout 10s adb shell getprop ro.product.cpu.abi | tr -d '\r')
    if [ "$api" != "$1" ] || [ "$abi" != x86_64 ]; then
        echo "::error::Unexpected emulator API/ABI: $api/$abi (expected $1/x86_64)"
        return 1
    fi

    # sys.boot_completed does not verify Package Manager can serve requests.
    for ((attempt = 0; attempt < 15; attempt++)); do
        if timeout 4s adb shell pm path android | tr -d '\r' | grep '^package:'; then
            timeout 10s adb shell df -k /data
            return
        fi
        sleep 2
    done
    echo "::error::Package Manager did not become ready on API $api"
    return 1
}

collect_emulator_failure() {
    {
        timeout 10s adb devices -l || true
        timeout 10s adb shell df -k /data || true
        timeout 15s adb logcat -d -b main -b system -b crash -v threadtime \
            AndroidRuntime:E PackageManager:V PackageInstaller:V installd:V \
            RealtimeVad:V VadSdkBenchmark:I TestRunner:I '*:S' || true
    } >> "$1" 2>&1
}
