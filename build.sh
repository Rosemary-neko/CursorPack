#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
ANDROID_JAR=/root/android-sdk/platforms/android-35/android.jar
XPOSED_JAR=/tmp/xapi/api-82.jar
AAPT2=/opt/aapt2-termux/bin/aapt2
ZIPALIGN=/usr/lib/android-sdk/build-tools/debian/zipalign
APKSIGNER=/usr/bin/apksigner
D8_JAR=/root/android-sdk/build-tools/35.0.0/lib/d8.jar

BUILD=build
rm -rf "$BUILD"
mkdir -p "$BUILD/classes" "$BUILD/dex" "$BUILD/res_compiled"

echo "== aapt2 compile =="
"$AAPT2" compile --dir app/src/main/res -o "$BUILD/res.zip"
# If compile --dir produced archive with res entries inside res.zip directly:
cp "$BUILD/res.zip" "$BUILD/res_compiled.zip"

echo "== aapt2 link =="
"$AAPT2" link \
  -I "$ANDROID_JAR" \
  --manifest app/src/main/AndroidManifest.xml \
  --java "$BUILD/gen" \
  -A app/src/main/assets \
  -o "$BUILD/base.apk" \
  "$BUILD/res_compiled.zip"

echo "== javac =="
find app/src/main/java -name "*.java" > "$BUILD/sources.txt"
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options \
  -cp "$ANDROID_JAR:$XPOSED_JAR" \
  -d "$BUILD/classes" \
  @"$BUILD/sources.txt"

if [ ! -f "$BUILD/classes/io/github/yg/cursorpack/hook/HookEntry.class" ]; then
  echo "javac failed to produce HookEntry.class"
  javac -encoding UTF-8 -source 8 -target 8 -cp "$ANDROID_JAR:$XPOSED_JAR" -d "$BUILD/classes" @"$BUILD/sources.txt"
  exit 1
fi

echo "== d8 =="
java -cp "$D8_JAR" com.android.tools.r8.D8 \
  --min-api 29 --lib "$ANDROID_JAR" \
  --output "$BUILD/dex" \
  $(find "$BUILD/classes" -name "*.class")

cp "$BUILD/base.apk" "$BUILD/merged.apk"
python3 - "$BUILD/merged.apk" "$BUILD/dex/classes.dex" <<'PY'
import sys, zipfile
apk, dex = sys.argv[1], sys.argv[2]
data = open(dex,'rb').read()
with zipfile.ZipFile(apk, 'a', zipfile.ZIP_DEFLATED) as z:
    z.writestr('classes.dex', data)
PY

"$ZIPALIGN" -f -p 4 "$BUILD/merged.apk" "$BUILD/aligned.apk"

cp tools/cursor.keystore "$BUILD/cursor.keystore"

"$APKSIGNER" sign --ks "$BUILD/cursor.keystore" --ks-pass pass:android --key-pass pass:android \
  --v1-signing-enabled true --v2-signing-enabled true \
  --out MiCursorTheme-v1.0.apk "$BUILD/aligned.apk"

"$APKSIGNER" verify --verbose MiCursorTheme-v1.0.apk
ls -lh MiCursorTheme-v1.0.apk
