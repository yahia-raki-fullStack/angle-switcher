#!/usr/bin/env bash
# Builds and signs the APK with the Android SDK tools only (no Gradle).
set -euo pipefail
: "${ANDROID_HOME:?}" "${KEYSTORE_FILE:?}" "${KEYSTORE_PASSWORD:?}"
TOOLS="$ANDROID_HOME/build-tools/$(ls "$ANDROID_HOME/build-tools" | grep -E '^[0-9.]+$' | sort -V | tail -1)"
PLATFORM="$ANDROID_HOME/platforms/$(ls "$ANDROID_HOME/platforms" | grep -E '^android-[0-9.]+$' | sort -V | tail -1)/android.jar"
echo "Using $TOOLS and $PLATFORM"
rm -rf out && mkdir -p out/classes out/dex
"$TOOLS/aapt2" compile --dir res -o out/res.zip
"$TOOLS/aapt2" link -o out/base.apk -I "$PLATFORM" --manifest AndroidManifest.xml \
  --min-sdk-version 31 --target-sdk-version 34 \
  --version-code "${VERSION_CODE:-1}" --version-name "1.${VERSION_CODE:-1}" out/res.zip
find src -name '*.java' > out/sources.txt
javac -encoding UTF-8 -source 11 -target 11 -classpath "$PLATFORM" -d out/classes @out/sources.txt
find out/classes -name '*.class' > out/classes.txt
"$TOOLS/d8" --release --min-api 31 --lib "$PLATFORM" --output out/dex @out/classes.txt
(cd out/dex && zip -q ../base.apk classes.dex)
"$TOOLS/zipalign" -f 4 out/base.apk out/aligned.apk
"$TOOLS/apksigner" sign --ks "$KEYSTORE_FILE" --ks-type PKCS12 --ks-pass env:KEYSTORE_PASSWORD \
  --out out/angle-switcher.apk out/aligned.apk
"$TOOLS/apksigner" verify --verbose out/angle-switcher.apk | head -5
