#!/usr/bin/env bash
# Source verification only: compile resources and Java, then run JVM tests. No APK or signing.
set -euo pipefail
cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."
if ! javac -version 2>&1 | grep -q "^javac 17\."; then
    echo "Source checks require JDK 17 for Build Tools 34.0.0 compatibility." >&2
    exit 2
fi
sdk=${ANDROID_SDK_ROOT:-${ANDROID_HOME:-/opt/android-sdk}}
platform="$sdk/platforms/android-34/android.jar"
aapt="$sdk/build-tools/34.0.0/aapt2"

if [[ ! -f "$platform" || ! -x "$aapt" ]]; then
    printf '%s\n' 'Set ANDROID_SDK_ROOT to an SDK with platforms;android-34 and build-tools;34.0.0.' >&2
    exit 2
fi
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
mkdir -p "$work"/{gen,classes,tests,dex}
"$aapt" compile --dir res -o "$work/res.zip"
"$aapt" link --static-lib -o "$work/linked-res.zip" -I "$platform" \
    --manifest AndroidManifest.xml "$work/res.zip" \
    --java "$work/gen" --min-sdk-version 30 --target-sdk-version 34
mapfile -d '' sources < <(find src "$work/gen" -name '*.java' -print0)
javac -g --release 8 -Xlint:-options -encoding UTF-8 -classpath "$platform" -d "$work/classes" "${sources[@]}"
javac -g --release 8 -Xlint:-options -encoding UTF-8 -classpath "$work/classes" \
    -d "$work/tests" tests/com/stepx/swipegallery/*Test.java
mapfile -d '' classes < <(find "$work/classes" -name '*.class' -print0)
"$(dirname -- "$aapt")/d8" --release --min-api 30 --lib "$platform" --output "$work/dex" "${classes[@]}"
java -classpath "$work/classes:$work/tests" com.stepx.swipegallery.GalleryLogicTest
java -classpath "$work/classes:$work/tests" com.stepx.swipegallery.ViewerMotionTest
java -classpath "$work/classes:$work/tests" com.stepx.swipegallery.ViewerStabilityTest
java -classpath "$work/classes:$work/tests" com.stepx.swipegallery.ViewerFingerTest
java -classpath "$work/classes:$work/tests" com.stepx.swipegallery.MotionPhotoMetadataTest
java -classpath "$work/classes:$work/tests" com.stepx.swipegallery.VideoSpeedTest
java -classpath "$work/classes:$work/tests" com.stepx.swipegallery.VideoFrameTimelineTest
