# Investier for Android

A standalone Android app. Type a target and a plain-English instruction, and it
runs real read-only diagnostics **from the phone itself** — no laptop, no cloud,
no API keys. It is the same engine and scoring model as the web platform, ported
to Kotlin.

## What it checks

Reachability, HTTP status, HTTPS, TLS certificate and expiry, security headers,
cookie flags, latency, page weight, compression, caching, title, meta
description, Open Graph, JSON-LD, responsive viewport, `lang`, headings, image
alt text, placeholder copy, and JavaScript-app detection — then scores 0-100,
lists defects by severity, names missing capabilities, predicts risk and gives a
ship / no-ship verdict.

## Build the APK

```bash
# Needs JDK 17+, Android SDK (platform 34, build-tools 34.0.0) and Gradle 8.x.
export ANDROID_HOME=/path/to/android-sdk
./scripts/build_apk.sh          # writes ./Investier.apk
```

Or with Gradle directly:

```bash
cd mobile
ANDROID_HOME=/path/to/android-sdk gradle assembleDebug
# app/build/outputs/apk/debug/app-debug.apk
```

## Install on your phone

1. Copy `Investier.apk` to the phone (USB, email, Drive, or `adb install Investier.apk`).
2. Tap the file. Android will ask to allow installs from this source — allow it.
   (This is a debug-signed build, so the "unknown sources" prompt is expected.)
3. Open **Investier**, enter a target such as `https://example.com` and an
   instruction, then tap **RUN DIAGNOSTIC**.

Requires Android 7.0 (API 24) or newer.

## Layout

```
app/src/main/java/dev/investier/app/
  Engine.kt        on-device probes + scoring + report (pure JVM, unit-testable)
  Models.kt        report data classes
  MainActivity.kt  native UI
```

`Engine.kt` has no Android dependencies, so it can be run and tested on a plain
JVM without an emulator.
