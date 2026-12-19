#!/usr/bin/env bash
# Runs inside the emulator step: device tests, then copies screenshots and logs off the emulator.
set -u
mkdir -p ci-out/screens
adb logcat -c || true
./gradlew :videoplayer:connectedDebugAndroidTest --stacktrace
status=$?
adb pull /sdcard/Download/cine-ci ci-out/screens/ || true
adb logcat -d -v time > ci-out/logcat-full.txt || true
grep -E "CineTest|AndroidRuntime|FATAL|libvlc|VLC" ci-out/logcat-full.txt | tail -400 > ci-out/logcat-filtered.txt || true
echo "device tests exit code: $status"
exit $status
