#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
ANDROID_JAR=/root/android-sdk/platforms/android-35/android.jar
AAPT2=/opt/aapt2-termux/bin/aapt2
ZIPALIGN=/usr/lib/android-sdk/build-tools/debian/zipalign
APKSIGNER=/usr/bin/apksigner
D8_JAR=/root/android-sdk/build-tools/35.0.0/lib/d8.jar

API_JAR=/tmp/libxp102/api.jar
SVC_JAR=/tmp/libxp102/service.jar
IF_JAR=/tmp/libxp102/interface.jar
ANN_JAR=/tmp/libxp102/ann.jar

BUILD=build-v2
rm -rf "$BUILD"
mkdir -p "$BUILD/classes" "$BUILD/lib_classes" "$BUILD/dex" "$BUILD/out"

echo "== aapt2 =="
"$AAPT2" compile --dir app-v2/src/main/res -o "$BUILD/res.zip"
"$AAPT2" link \
  -I "$ANDROID_JAR" \
  --manifest app-v2/src/main/AndroidManifest.xml \
  --java "$BUILD/gen" \
  -o "$BUILD/base.apk" \
  "$BUILD/res.zip"

echo "== javac module sources =="
find app-v2/src/main/java -name "*.java" > "$BUILD/sources.txt"
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options \
  -cp "$ANDROID_JAR:$API_JAR:$SVC_JAR:$IF_JAR:$ANN_JAR" \
  -d "$BUILD/classes" @"$BUILD/sources.txt"

echo "== compile service.jar library classes for app-side use (exclude api package) =="
mkdir -p "$BUILD/svc_jar_extract"
cd "$BUILD/svc_jar_extract"
python3 - <<'PY'
import zipfile, os
# BOTH service.jar (XposedService/XposedServiceHelper/RemotePreferences/XposedProvider)
# AND interface.jar (IXposedService AIDL stub/proxy + callbacks) are required at runtime.
# Missing IXposedService$Stub causes NoClassDefFoundError inside XposedServiceHelper.onBinderReceived,
# so the service listener never fires and UI stays "未连接".
for jar in ['/tmp/libxp102/service.jar', '/tmp/libxp102/interface.jar']:
    z = zipfile.ZipFile(jar)
    for n in z.namelist():
        if not n.endswith('.class'): continue
        if n.startswith('io/github/libxposed/service/'):
            os.makedirs(os.path.dirname(n), exist_ok=True)
            open(n, 'wb').write(z.read(n))
PY
cd ../..

echo "== d8 =="
# Module classes + io/github/libxposed/service classes (NOT io/github/libxposed/api classes -> parent-loaded)
python3 - <<'PY'
import subprocess, glob, os
classes = glob.glob('build-v2/classes/**/*.class', recursive=True)
svc_classes = glob.glob('build-v2/svc_jar_extract/**/*.class', recursive=True)
# Filter out BuildConfig / R if needed (we have our own R in build-v2/gen or compiled? aapt2 link --java didn't compile R.java, so no R refs needed)
print("module classes:", len(classes), "service lib classes:", len(svc_classes))
subprocess.check_call(['java','-cp','/root/android-sdk/build-tools/35.0.0/lib/d8.jar','com.android.tools.r8.D8',
    '--min-api','29','--lib','/root/android-sdk/platforms/android-35/android.jar',
    '--classpath','/tmp/libxp102/api.jar',
    '--output','build-v2/dex'] + classes + svc_classes)
PY

cp "$BUILD/base.apk" "$BUILD/merged.apk"
python3 - "$BUILD/merged.apk" "$BUILD/dex/classes.dex" app-v2/src/main/resources <<'PY'
import sys, zipfile, os
apk, dex, resdir = sys.argv[1], sys.argv[2], sys.argv[3]
with zipfile.ZipFile(apk, 'a', zipfile.ZIP_DEFLATED) as z:
    z.writestr('classes.dex', open(dex,'rb').read())
    for root, _, files in os.walk(resdir):
        for f in files:
            p = os.path.join(root, f)
            arc = os.path.relpath(p, resdir)
            z.writestr(arc, open(p, 'rb').read())
            print("added asset:", arc)
PY

"$ZIPALIGN" -f -p 4 "$BUILD/merged.apk" "$BUILD/aligned.apk"
"$APKSIGNER" sign --ks tools/cursor.keystore --ks-pass pass:android --key-pass pass:android \
  --v1-signing-enabled true --v2-signing-enabled true \
  --out MiCursorTheme-v2.24.apk "$BUILD/aligned.apk"

"$APKSIGNER" verify --verbose MiCursorTheme-v2.24.apk
ls -lh MiCursorTheme-v2.24.apk
