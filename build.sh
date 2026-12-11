#!/usr/bin/env bash
# Explicit local APK build. Use scripts/check.sh for validation without packaging.
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")"
if ! javac -version 2>&1 | grep -q "^javac 17\."; then
    echo "Build requires JDK 17 for Build Tools 34.0.0 compatibility." >&2
    exit 2
fi
SDK=${ANDROID_SDK_ROOT:-${ANDROID_HOME:-/opt/android-sdk}}
BT="$SDK/build-tools/34.0.0"
PLAT="$SDK/platforms/android-34/android.jar"
[[ -x "$BT/aapt2" && -f "$PLAT" ]] || {
    echo 'Install Android SDK platforms;android-34 and build-tools;34.0.0.' >&2
    exit 2
}
if [[ -n ${KEYSTORE:-} ]]; then
    [[ -f "$KEYSTORE" ]] || { echo 'KEYSTORE file not found.' >&2; exit 2; }
    : "${KS_ALIAS:?Set KS_ALIAS when providing a keystore}"
    : "${KS_PASS:?Set KS_PASS when providing a keystore}"
    export KS_PASS
    export KEY_PASS=${KEY_PASS:-$KS_PASS}
fi
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
mkdir -p "$work"/{gen,classes,dex} build
"$BT/aapt2" compile --dir res -o "$work/res.zip"
"$BT/aapt2" link -o "$work/base.apk" -I "$PLAT" --manifest AndroidManifest.xml \
    "$work/res.zip" --java "$work/gen" --min-sdk-version 30 --target-sdk-version 34
mapfile -d '' sources < <(find src "$work/gen" -name '*.java' -print0)
javac -g --release 8 -encoding UTF-8 -classpath "$PLAT" -d "$work/classes" "${sources[@]}"
mapfile -d '' classes < <(find "$work/classes" -name '*.class' -print0)
"$BT/d8" --release --min-api 30 --lib "$PLAT" --output "$work/dex" "${classes[@]}"
python3 - "$work" <<'PYTHON'
from pathlib import Path
import sys
import zipfile

root = Path(sys.argv[1])
with zipfile.ZipFile(root / 'base.apk', 'a', zipfile.ZIP_DEFLATED) as apk:
    for dex in sorted((root / 'dex').glob('classes*.dex')):
        apk.write(dex, dex.name)
PYTHON
"$BT/zipalign" -f 4 "$work/base.apk" "$work/aligned.apk"
if [[ -n ${KEYSTORE:-} ]]; then
    "$BT/apksigner" sign --ks "$KEYSTORE" --ks-key-alias "$KS_ALIAS" \
        --ks-pass env:KS_PASS --key-pass env:KEY_PASS --out "$work/signed.apk" "$work/aligned.apk"
    "$BT/apksigner" verify "$work/signed.apk"
    mv -- "$work/signed.apk" build/SwipeGallery.apk
    printf '%s\n' build/SwipeGallery.apk
else
    mv -- "$work/aligned.apk" build/SwipeGallery-unsigned.apk
    printf '%s\n' build/SwipeGallery-unsigned.apk
fi
