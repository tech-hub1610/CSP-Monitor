#!/usr/bin/env bash
set -euo pipefail

PROJECT_DIR="/sdcard/prjcts/reprot"
DOWNLOAD_APK="/sdcard/Download/CSP-Monitor-debug.apk"
BUILT_APK="$PROJECT_DIR/app/build/outputs/apk/debug/app-debug.apk"

export JAVA_HOME="/usr/lib/jvm/java-17-openjdk-arm64"
export ANDROID_HOME="/opt/android-sdk"
export PATH="$JAVA_HOME/bin:/opt/gradle/gradle-8.9/bin:$PATH"

echo "=========================================================="
echo "Building CSP Monitor Debug APK"
echo "=========================================================="
echo "JAVA_HOME:    $JAVA_HOME"
echo "ANDROID_HOME: $ANDROID_HOME"
echo "Project:      $PROJECT_DIR"
echo ""

cd "$PROJECT_DIR"

# Run unit tests (pass --skip-tests to skip unit tests if desired)
if [[ "${1:-}" == "--skip-tests" ]]; then
    echo ">>> Skipping unit tests (--skip-tests)"
    gradle assembleDebug --no-daemon
else
    echo ">>> Running unit tests & building Debug APK..."
    gradle testDebugUnitTest assembleDebug --no-daemon
fi

if [[ ! -f "$BUILT_APK" ]]; then
    echo "ERROR: Expected APK not found at $BUILT_APK"
    exit 1
fi

echo ""
echo ">>> Verifying APK signature..."
apksigner verify -v "$BUILT_APK"

echo ""
echo ">>> Copying Debug APK to Downloads..."
mkdir -p /sdcard/Download
cp -f "$BUILT_APK" "$DOWNLOAD_APK"

echo ""
echo "=========================================================="
echo "BUILD COMPLETE!"
echo "Project APK:  $BUILT_APK"
echo "Download APK: $DOWNLOAD_APK"
ls -lh "$BUILT_APK" "$DOWNLOAD_APK"
echo "=========================================================="
