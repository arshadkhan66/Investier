#!/usr/bin/env bash
# Build the Investier Android APK.
#
# Requirements: JDK 17+, Android SDK (platform 34 + build-tools 34.0.0), Gradle 8.x.
# Set ANDROID_HOME (or put sdk.dir in mobile/local.properties).
set -e
cd "$(dirname "$0")"

: "${ANDROID_HOME:?set ANDROID_HOME to your Android SDK path}"
GRADLE="${GRADLE:-gradle}"

cd mobile
"$GRADLE" assembleDebug
cp app/build/outputs/apk/debug/app-debug.apk ../Investier.apk
echo "Built: $(cd .. && pwd)/Investier.apk"
