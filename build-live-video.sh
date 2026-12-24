#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
sdk=${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}
jdk=${JAVA_BUILD_BIN:-/usr/lib/jvm/java-17-openjdk-amd64/bin}
tools="$sdk/build-tools/35.0.0"
android="$sdk/platforms/android-35/android.jar"
out=build/live-video
mkdir -p "$out/classes" "$out/dex"
"$jdk/javac" -source 8 -target 8 -cp "$android" -d "$out/classes" \
    live-video/src/pl/agentmonitor/live/*.java
"$jdk/java" -cp "$tools/lib/d8.jar" com.android.tools.r8.D8 \
    --min-api 15 --lib "$android" --output "$out/dex" \
    "$out"/classes/pl/agentmonitor/live/*.class
"$tools/aapt" package -f -M live-video/AndroidManifest.xml -I "$android" -F "$out/unsigned.apk"
apk="$PWD/$out/unsigned.apk"
(cd "$out/dex" && zip -q "$apk" classes.dex)
if [ ! -f "$out/debug.keystore" ]; then
    "$jdk/keytool" -genkeypair -keystore "$out/debug.keystore" -storepass android \
        -keypass android -alias androiddebugkey -dname "CN=Local Tablet Development" \
        -keyalg RSA -keysize 2048 -validity 3650
fi
"$jdk/java" -jar "$tools/lib/apksigner.jar" sign --ks "$out/debug.keystore" \
    --ks-pass pass:android --key-pass pass:android --min-sdk-version 15 \
    --out "$out/live-video.apk" "$out/unsigned.apk"
"$jdk/java" -jar "$tools/lib/apksigner.jar" verify --min-sdk-version 15 "$out/live-video.apk"
