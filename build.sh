#!/bin/sh
# Builds out/tv.apk and out/version.txt. Needs a JDK and these Ubuntu packages:
#   sudo apt install aapt apksigner zipalign dalvik-exchange libandroid-23-java
#
# VERSION   the version number (default 1). Must go up for the TV to take an update.
# KEYSTORE  the signing key file. Without it the APK is built but not signed, so it can't be installed.
set -eu
cd "$(dirname "$0")"
VERSION=${VERSION:-1}
KEYSTORE=${KEYSTORE:-}
JAR=/usr/lib/android-sdk/platforms/android-23/android.jar

rm -rf out
mkdir -p out/classes out/gen
# 1. Number the images so the code can refer to them, then Java source to Java bytecode
aapt package -f -m -J out/gen -M AndroidManifest.xml -S res -I "$JAR"
javac -nowarn --release 8 -cp "$JAR" -d out/classes src/home/tv/*.java out/gen/home/tv/R.java
# 2. Java bytecode to the format Android runs
dalvik-exchange --dex --min-sdk-version=26 --output=out/classes.dex out/classes
# 3. Manifest, text and images into an APK, then add the code
aapt package -f -M AndroidManifest.xml -S res -I "$JAR" \
  --version-code "$VERSION" --version-name "$VERSION" -F out/raw.apk
(cd out && aapt add raw.apk classes.dex >/dev/null)
zipalign -f 4 out/raw.apk out/unsigned.apk
# 4. Sign it. Android only installs an update signed with the same key as the installed app.
if [ -n "$KEYSTORE" ]; then
  apksigner sign --ks "$KEYSTORE" --ks-pass pass:android --min-sdk-version 26 \
    --v4-signing-enabled false --out out/tv.apk out/unsigned.apk
  apksigner verify --min-sdk-version 26 out/tv.apk
fi
echo "$VERSION" > out/version.txt
rm -rf out/classes out/gen out/classes.dex out/raw.apk
