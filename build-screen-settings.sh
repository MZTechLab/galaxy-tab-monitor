#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
sdk=${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}
java_bin=${JAVA_BUILD_BIN:-/usr/lib/jvm/java-17-openjdk-amd64/bin}
tools="$sdk/build-tools/35.0.0"
android="$sdk/platforms/android-35/android.jar"
out=build/screen-settings
mkdir -p "$out/classes" "$out/dex" build/wake-screen
"$java_bin/javac" -source 8 -target 8 -cp "$android" -d "$out/classes" \
    screen-settings/src/pl/agentmonitor/settings/ScreenSettings.java
"$java_bin/java" -cp "$tools/lib/d8.jar" com.android.tools.r8.D8 \
    --min-api 15 --lib "$android" --output "$out/dex" \
    "$out/classes/pl/agentmonitor/settings/ScreenSettings.class"
"$tools/aapt" package -f -M screen-settings/AndroidManifest.xml -I "$android" \
    -F "$out/unsigned.apk"
apk="$PWD/$out/unsigned.apk"
(cd "$out/dex" && zip -q "$apk" classes.dex)
if [ ! -f "$out/debug.keystore" ]; then
    "$java_bin/keytool" -genkeypair -keystore "$out/debug.keystore" -storepass android \
        -keypass android -alias androiddebugkey -dname "CN=Local Tablet Development" \
        -keyalg RSA -keysize 2048 -validity 3650
fi
"$java_bin/java" -jar "$tools/lib/apksigner.jar" sign --ks "$out/debug.keystore" \
    --ks-pass pass:android --key-pass pass:android --min-sdk-version 15 \
    --out "$out/screen-settings.apk" "$out/unsigned.apk"
"$java_bin/java" -jar "$tools/lib/apksigner.jar" verify --min-sdk-version 15 "$out/screen-settings.apk"
"$java_bin/javac" -source 8 -target 8 -cp "$android" -d build/wake-screen WakeScreen.java
"$java_bin/java" -cp "$tools/lib/d8.jar" com.android.tools.r8.D8 \
    --min-api 15 --lib "$android" --output build/wake-screen build/wake-screen/WakeScreen.class
