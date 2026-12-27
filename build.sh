#!/usr/bin/env bash
# Build one app on Ubuntu: ./build.sh dex-cleaner|tcl-cleaner
# Needs: default-jdk aapt apksigner zipalign dalvik-exchange android-sdk-platform-23
set -euo pipefail
cd "$(dirname "$0")/${1:?usage: build.sh dex-cleaner|tcl-cleaner}"
JAR=/usr/lib/android-sdk/platforms/android-23/android.jar
mkdir -p build/classes
javac -nowarn -encoding utf-8 -source 8 -target 8 -bootclasspath "$JAR" -d build/classes src/tv/*/*.java
dalvik-exchange --dex --output=build/classes.dex build/classes
aapt package -f -M AndroidManifest.xml -S res -I "$JAR" -F build/unaligned.apk
(cd build && aapt add unaligned.apk classes.dex)
zipalign -f 4 build/unaligned.apk build/aligned.apk
[[ -f build/key.jks ]] || keytool -genkeypair -keystore build/key.jks -storepass android -keypass android \
    -alias k -keyalg RSA -keysize 2048 -validity 10000 -dname CN=tvcleaner
apksigner sign --ks build/key.jks --ks-pass pass:android --out build/app.apk build/aligned.apk
echo "Ready: $PWD/build/app.apk"
