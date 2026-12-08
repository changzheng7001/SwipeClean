#!/usr/bin/env bash
# 无 Gradle 的最小构建：aapt2 + javac + d8 + zipalign + apksigner
set -e
SDK="${ANDROID_SDK_ROOT:-/opt/android-sdk}"
BT="$(ls -d "$SDK"/build-tools/* | tail -1)"
PLAT="$(ls -d "$SDK"/platforms/android-* | tail -1)/android.jar"
KS="${KEYSTORE:-$HOME/keystore/swipe.jks}"
KS_PASS="${KS_PASS:-stepx123}"

rm -rf build && mkdir -p build/gen build/classes
"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -o build/base.apk -I "$PLAT" --manifest AndroidManifest.xml \
  build/res.zip --java build/gen --min-sdk-version 26 --target-sdk-version 34 --auto-add-overlay
javac -encoding UTF-8 -nowarn -classpath "$PLAT" -d build/classes $(find src build/gen -name '*.java')
"$BT/d8" --release --min-api 26 --lib "$PLAT" --output build $(find build/classes -name '*.class')

python3 - <<'PY'
import zipfile, shutil
shutil.copy('build/base.apk', 'build/unsigned.apk')
with zipfile.ZipFile('build/unsigned.apk', 'a', zipfile.ZIP_DEFLATED) as z:
    z.write('build/classes.dex', 'classes.dex')
PY

"$BT/zipalign" -f 4 build/unsigned.apk build/aligned.apk
if [ -f "$KS" ]; then
  "$BT/apksigner" sign --ks "$KS" --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" \
    --out build/SwipeClean.apk build/aligned.apk
  echo "signed -> build/SwipeClean.apk"
else
  cp build/aligned.apk build/SwipeClean-unsigned.apk
  echo "no keystore, unsigned -> build/SwipeClean-unsigned.apk"
fi
