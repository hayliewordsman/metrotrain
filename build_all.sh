#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
SDK="${ANDROID_HOME:-/opt/android-sdk}"
BUILD_TOOLS="${BUILD_TOOLS:-$SDK/build-tools/35.0.0}"
ANDROID_JAR="$SDK/platforms/android-17/android.jar"
NDK="${NDK_HOME:-$SDK/ndk/21.4.7075529}"
KEYSTORE="$ROOT/keystore/metrosuite.jks"
RELEASES="$ROOT/releases"

mkdir -p "$RELEASES"

# Optional: pass app names (e.g. ./build_all.sh MetroPhotos MetroMedia) to build only those.
WANTED=" $* "
want() { [ "$WANTED" = "  " ] || [[ "$WANTED" == *" $1 "* ]]; }

build_apk() {
  local name="$1"
  local app_dir="$2"
  local extra_aapt_flags="$3"
  local include_jni="$4"
  local extra_jar="$5"
  local out="/tmp/metro-build-$name"

  echo "=== Building $name.apk (API 17 / Android 4.2.2) ==="
  rm -rf "$out"
  mkdir -p "$out/res_flat" "$out/gen" "$out/classes" "$out/dex"

  "$BUILD_TOOLS/aapt2" compile --dir "$app_dir/res" -o "$out/res_flat/res.zip"
  # shellcheck disable=SC2086
  "$BUILD_TOOLS/aapt2" link \
    -o "$out/unsigned.apk" \
    -I "$ANDROID_JAR" \
    --manifest "$app_dir/AndroidManifest.xml" \
    --min-sdk-version 17 \
    --target-sdk-version 17 \
    $extra_aapt_flags \
    -A "$app_dir/assets" \
    --java "$out/gen" \
    "$out/res_flat/res.zip"

  find "$ROOT/shared/metro-theme/src" "$app_dir/src" "$out/gen" -name "*.java" > "$out/sources.txt"
  local cp_arg="$ANDROID_JAR"
  if [ -n "$extra_jar" ]; then
    cp_arg="$ANDROID_JAR:$extra_jar"
  fi
  javac -source 8 -target 8 -bootclasspath "$ANDROID_JAR" -classpath "$cp_arg" -d "$out/classes" @"$out/sources.txt"

  if [ -n "$extra_jar" ]; then
    "$BUILD_TOOLS/d8" --min-api 17 --lib "$ANDROID_JAR" --output "$out/dex" $(find "$out/classes" -name "*.class") "$extra_jar"
  else
    "$BUILD_TOOLS/d8" --min-api 17 --lib "$ANDROID_JAR" --output "$out/dex" $(find "$out/classes" -name "*.class")
  fi
  cp "$out/dex/classes.dex" "$out/classes.dex"

  if [ "$include_jni" = "ndk" ]; then
    if [ -x "$NDK/ndk-build" ]; then
      "$NDK/ndk-build" -C "$app_dir" NDK_OUT="/tmp/metro-obj-$name" NDK_LIBS_OUT="$app_dir/libs" -j4
    fi
    mkdir -p "$out/lib/armeabi-v7a" "$out/lib/x86"
    cp "$app_dir/libs/armeabi-v7a/"*.so "$out/lib/armeabi-v7a/"
    cp "$app_dir/libs/x86/"*.so "$out/lib/x86/"
    (cd "$out" && zip -q unsigned.apk classes.dex lib/armeabi-v7a/*.so lib/x86/*.so)
  elif [ "$include_jni" = "prebuilt" ]; then
    mkdir -p "$out/lib/armeabi-v7a" "$out/lib/x86"
    cp "$app_dir/libs/armeabi-v7a/"*.so "$out/lib/armeabi-v7a/"
    cp "$app_dir/libs/x86/"*.so "$out/lib/x86/"
    (cd "$out" && zip -q unsigned.apk classes.dex lib/armeabi-v7a/*.so lib/x86/*.so)
  elif [ "$include_jni" = "prebuilt-armv7" ]; then
    mkdir -p "$out/lib/armeabi-v7a"
    cp "$app_dir/libs/armeabi-v7a/"*.so "$out/lib/armeabi-v7a/"
    (cd "$out" && zip -q unsigned.apk classes.dex lib/armeabi-v7a/*.so)
  elif [ "$include_jni" = "prebuilt-x86" ]; then
    mkdir -p "$out/lib/x86"
    cp "$app_dir/libs/x86/"*.so "$out/lib/x86/"
    (cd "$out" && zip -q unsigned.apk classes.dex lib/x86/*.so)
  else
    (cd "$out" && zip -q unsigned.apk classes.dex)
  fi

  "$BUILD_TOOLS/zipalign" -f -p 4 "$out/unsigned.apk" "$out/aligned.apk"
  "$BUILD_TOOLS/apksigner" sign \
    --ks "$KEYSTORE" \
    --ks-pass pass:metrosuite \
    --key-pass pass:metrosuite \
    --ks-key-alias metrosuite \
    --min-sdk-version 17 \
    --v1-signing-enabled true \
    --v2-signing-enabled true \
    --v4-signing-enabled false \
    --out "$RELEASES/$name.apk" \
    "$out/aligned.apk"

  "$BUILD_TOOLS/apksigner" verify --min-sdk-version 17 "$RELEASES/$name.apk"
  echo "OK: $RELEASES/$name.apk ($(du -h "$RELEASES/$name.apk" | cut -f1))"
}

want MetroLauncher && build_apk "MetroLauncher"   "$ROOT/metro-launcher"   ""                                                      "none"     ""
want MetroKeyboard && build_apk "MetroKeyboard"   "$ROOT/metro-keyboard"   "--extra-packages com.android.inputmethod.latin -0 .dict" "ndk"      ""
want MetroLockScreen && build_apk "MetroLockScreen" "$ROOT/metro-lockscreen" ""                                                      "none"     ""
want MetroCalculator && build_apk "MetroCalculator" "$ROOT/metro-calculator" ""                                                      "none"     "$ROOT/metro-calculator/libs/arity-2.1.2.jar"
want MetroMedia && build_apk "MetroMedia"      "$ROOT/metro-media"      ""                                                      "prebuilt" ""
want MetroPhotos && build_apk "MetroPhotos"     "$ROOT/metro-photos"     ""                                                      "none"     ""
want MetroContacts && build_apk "MetroContacts"   "$ROOT/metro-contacts"   ""                                                      "none"     ""
want MetroFiles && build_apk "MetroFiles"      "$ROOT/metro-files"      ""                                                      "none"     ""
want MetroClock && build_apk "MetroClock"      "$ROOT/metro-clock"      ""                                                      "none"     ""
want MetroNotes && build_apk "MetroNotes"      "$ROOT/metro-notes"      ""                                                      "none"     ""
want MetroMaps && build_apk "MetroMaps"       "$ROOT/metro-maps"       ""                                                      "none"     ""
want MetroAI && build_apk "MetroAI"         "$ROOT/metro-ai"         ""                                                      "none"     ""
want MetroGram && build_apk "MetroGram"       "$ROOT/metro-gram"       ""                                                      "prebuilt-armv7" ""
want MetroGram-x86 && build_apk "MetroGram-x86"   "$ROOT/metro-gram"       ""                                                      "prebuilt-x86"   ""

if want MetroKeyboard-en; then
echo "=== Building MetroKeyboard-en.apk (Slim English Dictionary, < 3 MB) ==="
SLIM_STAGE="/tmp/metro-kb-slim-src"
rm -rf "$SLIM_STAGE"
mkdir -p "$SLIM_STAGE"
cp -a "$ROOT/metro-keyboard/." "$SLIM_STAGE/"
find "$SLIM_STAGE/res/raw" -type f -name "*.dict" ! -name "main_en.dict" -delete 2>/dev/null || true
find "$SLIM_STAGE/res" -type f -name "main_*.dict" ! -name "main_en.dict" -delete 2>/dev/null || true
build_apk "MetroKeyboard-en" "$SLIM_STAGE" "--extra-packages com.android.inputmethod.latin -0 .dict" "prebuilt" ""
fi

echo "=== All MetroSuite APKs built and verified for Android 4.2.2 (API 17) ==="
ls -lh "$RELEASES"/*.apk

