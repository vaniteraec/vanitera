#!/bin/bash
# Compila MAOZ (basado en StradaOS, GPL-3.0) sin Gradle: aapt + javac + dx + apksigner.
# Necesita un jar del framework de Android 14 (org.robolectric:android-all:14-robolectric-10818077 de Maven Central)
# en ANDROID_ALL_JAR, porque el SDK local solo trae android-23.
set -e
cd "$(dirname "$0")"
AJ=${ANDROID_ALL_JAR:?pon en ANDROID_ALL_JAR la ruta de android-all-14-robolectric-10818077.jar}
SDK23=/usr/lib/android-sdk/platforms/android-23/android.jar
VERSION_CODE=10
VERSION_NAME="3.6"
OUT=build
rm -rf $OUT && mkdir -p $OUT/{gen,stub,cls}
# 3.3: voz sin internet = Vosk (Apache 2.0) + JNA (Apache 2.0), de Maven Central, verificados por SHA-256.
# Solo armeabi-v7a (la pantalla del Sail es Unisoc SC7731E, 32 bits). Se guardan en build-deps/ (no va al repositorio).
DEPS=build-deps
mkdir -p $DEPS
fetch() {
  if [ -f "$DEPS/$3" ] && echo "$2  $DEPS/$3" | sha256sum -c --quiet - 2>/dev/null; then return; fi
  curl -sSfL -o "$DEPS/$3.part" "$1"
  mv "$DEPS/$3.part" "$DEPS/$3"
  echo "$2  $DEPS/$3" | sha256sum -c --quiet -
}
fetch https://repo1.maven.org/maven2/com/alphacephei/vosk-android/0.3.47/vosk-android-0.3.47.aar e3b82bb877753569f5e5f007807e4bc6165c34ba04e772d1df93552af0d27ffa vosk-android-0.3.47.aar
fetch https://repo1.maven.org/maven2/net/java/dev/jna/jna/5.13.0/jna-5.13.0.aar 3a03daf5a7212201c3a9b44f734dfc9babb3addcb5cbfa639f9f535e887925c0 jna-5.13.0.aar
mkdir -p $OUT/deps/vosk $OUT/deps/jna $OUT/native/lib/armeabi-v7a
unzip -q -o $DEPS/vosk-android-0.3.47.aar classes.jar jni/armeabi-v7a/libvosk.so -d $OUT/deps/vosk
unzip -q -o $DEPS/jna-5.13.0.aar classes.jar jni/armeabi-v7a/libjnidispatch.so -d $OUT/deps/jna
cp $OUT/deps/vosk/jni/armeabi-v7a/libvosk.so $OUT/deps/jna/jni/armeabi-v7a/libjnidispatch.so $OUT/native/lib/armeabi-v7a/
# de Vosk solo Model/Recognizer/LibVosk (las clases org.vosk.android usan lambdas que dx no acepta con minSdk 16, y no se usan)
mkdir -p $OUT/deps/vosk/cls && (cd $OUT/deps/vosk/cls && unzip -q -o ../classes.jar 'org/vosk/*.class' -x 'org/vosk/android/*')
DEPJARS=$OUT/deps/vosk/cls:$OUT/deps/jna/classes.jar
sed -e 's/\${appLabel}/MAOZ/g' -e 's/\${applicationId}/com.maoz.launcher/g' \
    -e "s#<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\">#<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\" package=\"com.maoz.launcher\" android:versionCode=\"$VERSION_CODE\" android:versionName=\"$VERSION_NAME\"><uses-sdk android:minSdkVersion=\"16\" android:targetSdkVersion=\"28\"/>#" \
    src/main/AndroidManifest.xml > $OUT/AndroidManifest.xml
aapt package -f -m --custom-package com.stradaos.launcher -J $OUT/gen -M $OUT/AndroidManifest.xml -S src/main/res -A src/main/assets -I $SDK23 -F $OUT/res.apk
javac -nowarn --release 8 -cp "$AJ" -d $OUT/stub $(find src/hiddenapi -name '*.java') 2>&1 | grep -v -E 'Picked up|^warning' || true
javac -nowarn -encoding UTF-8 --release 8 -cp "$AJ:$OUT/stub:$DEPJARS" -d $OUT/cls $(find src/main/java src/github/java src/legacy/java $OUT/gen -name '*.java') 2>&1 | grep -v -E 'Picked up|^warning|^Note' || true
test -f $OUT/cls/com/stradaos/launcher/Main.class
dalvik-exchange --dex --min-sdk-version=16 --output=$OUT/classes.dex $OUT/cls $OUT/deps/vosk/cls $OUT/deps/jna/classes.jar 2>&1 | grep -v 'Picked up' || true
cp $OUT/res.apk $OUT/unsigned.apk
(cd $OUT && aapt add unsigned.apk classes.dex >/dev/null)
(cd $OUT/native && aapt add ../unsigned.apk lib/armeabi-v7a/libvosk.so lib/armeabi-v7a/libjnidispatch.so >/dev/null)
zipalign -f 4 $OUT/unsigned.apk $OUT/aligned.apk
KS=../twcore/keystore/twcore.jks
apksigner sign --ks "$KS" --ks-pass pass:twcore123 --key-pass pass:twcore123 --ks-key-alias twcore \
  --v4-signing-enabled false --out MAOZ.apk $OUT/aligned.apk
apksigner verify MAOZ.apk && ls -lh MAOZ.apk
