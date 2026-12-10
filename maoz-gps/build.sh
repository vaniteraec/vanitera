#!/bin/bash
# Compila «MAOZ GPS» (la app que va en el celular): aapt + javac + dex + apksigner, igual que MAOZ.
set -e
cd "$(dirname "$0")"
AJ=${ANDROID_ALL_JAR:?pon en ANDROID_ALL_JAR la ruta de android-all-14-robolectric-10818077.jar}
SDK23=/usr/lib/android-sdk/platforms/android-23/android.jar
OUT=build
rm -rf $OUT && mkdir -p $OUT/cls
aapt package -f -M src/main/AndroidManifest.xml -S src/main/res -I $AJ -F $OUT/res.apk
javac -nowarn -encoding UTF-8 --release 8 -cp "$AJ" -d $OUT/cls $(find src/main/java -name '*.java') 2>&1 | grep -v -E 'Picked up|^warning|^Note' || true
test -f $OUT/cls/com/maoz/gpsbt/MainActivity.class
dalvik-exchange --dex --min-sdk-version=21 --output=$OUT/classes.dex $OUT/cls 2>&1 | grep -v 'Picked up' || true
cp $OUT/res.apk $OUT/unsigned.apk
(cd $OUT && aapt add unsigned.apk classes.dex >/dev/null)
zipalign -f 4 $OUT/unsigned.apk $OUT/aligned.apk
KS=${MAOZ_KS:?pon MAOZ_KS=ruta de la keystore nueva}
PASS=$(cat ${MAOZ_KS_PASS:?pon MAOZ_KS_PASS=archivo con la clave})
apksigner sign --ks "$KS" --ks-pass pass:"$PASS" --key-pass pass:"$PASS" --ks-key-alias maoz37 \
  --v4-signing-enabled false --out MAOZ-GPS.apk $OUT/aligned.apk
apksigner verify MAOZ-GPS.apk && ls -lh MAOZ-GPS.apk
