#!/usr/bin/env bash
# Compila TW Core sin Gradle (aapt + javac + dx + apksigner).
# Requisitos (Ubuntu): apt-get install aapt dalvik-exchange apksigner zipalign android-sdk-platform-23
set -euo pipefail
cd "$(dirname "$0")"
SDK_JAR=${SDK_JAR:-/usr/lib/android-sdk/platforms/android-23/android.jar}
OUT=build
rm -rf "$OUT" && mkdir -p "$OUT/gen" "$OUT/obj"

aapt package -f -m -J "$OUT/gen" -M AndroidManifest.xml -S res -I "$SDK_JAR" -F "$OUT/unsigned.apk"
javac -nowarn -Xlint:-options --release 8 -encoding UTF-8 -classpath "$SDK_JAR" -d "$OUT/obj" \
  $(find src "$OUT/gen" -name '*.java')
dalvik-exchange --dex --min-sdk-version=21 --output="$OUT/classes.dex" "$OUT/obj"
(cd "$OUT" && aapt add -f unsigned.apk classes.dex >/dev/null)
zipalign -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

KS=keystore/twcore.jks
if [ ! -f "$KS" ]; then
  mkdir -p keystore
  keytool -genkeypair -keystore "$KS" -storepass twcore123 -keypass twcore123 -alias twcore \
    -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=TW Core, O=TW Core, C=CO" >/dev/null 2>&1
fi
apksigner sign --ks "$KS" --ks-pass pass:twcore123 --key-pass pass:twcore123 --ks-key-alias twcore \
  --v4-signing-enabled false --out TWCore.apk "$OUT/aligned.apk"
apksigner verify TWCore.apk && ls -lh TWCore.apk
