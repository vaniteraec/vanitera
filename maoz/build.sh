#!/bin/bash
# Compila MAOZ (basado en StradaOS, GPL-3.0) sin Gradle: aapt + javac + dx + apksigner.
# Necesita un jar del framework de Android 14 (org.robolectric:android-all:14-robolectric-10818077 de Maven Central)
# en ANDROID_ALL_JAR, porque el SDK local solo trae android-23.
set -e
cd "$(dirname "$0")"
AJ=${ANDROID_ALL_JAR:?pon en ANDROID_ALL_JAR la ruta de android-all-14-robolectric-10818077.jar}
SDK23=/usr/lib/android-sdk/platforms/android-23/android.jar
VERSION_CODE=3
VERSION_NAME="2.1"
OUT=build
rm -rf $OUT && mkdir -p $OUT/{gen,stub,cls}
sed -e 's/\${appLabel}/MAOZ/g' -e 's/\${applicationId}/com.maoz.launcher/g' \
    -e "s#<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\">#<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\" package=\"com.maoz.launcher\" android:versionCode=\"$VERSION_CODE\" android:versionName=\"$VERSION_NAME\"><uses-sdk android:minSdkVersion=\"16\" android:targetSdkVersion=\"28\"/>#" \
    src/main/AndroidManifest.xml > $OUT/AndroidManifest.xml
aapt package -f -m --custom-package com.stradaos.launcher -J $OUT/gen -M $OUT/AndroidManifest.xml -S src/main/res -A src/main/assets -I $SDK23 -F $OUT/res.apk
javac -nowarn --release 8 -cp "$AJ" -d $OUT/stub $(find src/hiddenapi -name '*.java') 2>&1 | grep -v -E 'Picked up|^warning' || true
javac -nowarn -encoding UTF-8 --release 8 -cp "$AJ:$OUT/stub" -d $OUT/cls $(find src/main/java src/github/java src/legacy/java $OUT/gen -name '*.java') 2>&1 | grep -v -E 'Picked up|^warning|^Note' || true
test -f $OUT/cls/com/stradaos/launcher/Main.class
dalvik-exchange --dex --min-sdk-version=16 --output=$OUT/classes.dex $OUT/cls 2>&1 | grep -v 'Picked up' || true
cp $OUT/res.apk $OUT/unsigned.apk
(cd $OUT && aapt add unsigned.apk classes.dex >/dev/null)
zipalign -f 4 $OUT/unsigned.apk $OUT/aligned.apk
KS=../twcore/keystore/twcore.jks
apksigner sign --ks "$KS" --ks-pass pass:twcore123 --key-pass pass:twcore123 --ks-key-alias twcore \
  --v4-signing-enabled false --out MAOZ.apk $OUT/aligned.apk
apksigner verify MAOZ.apk && ls -lh MAOZ.apk
