#!/usr/bin/env bash
# Builds Media3's FFmpeg sound decoder (libffmpegJNI.so) for arm64-v8a phones, so films whose sound
# is AC-3, E-AC-3 (Dolby), DTS or TrueHD play with sound on any phone, not only on phones that have
# a decoder for it.
#
# - The wrapper (app/src/main/cpp/ffmpeg) and the Java side (app/src/main/java/androidx/media3/decoder/ffmpeg)
#   come unchanged from AndroidX Media3 1.11.1 (Apache 2.0).
# - FFmpeg is built from its own release branch without any GPL or non-free parts, so it stays under
#   the LGPL 2.1; only sound decoders are switched on.
#
# The result is cached by CI. When this script fails, the app is built without it and plays sound
# through the phone's own decoders, as before.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
JNI_SRC="$ROOT/app/src/main/cpp/ffmpeg"
OUT_DIR="$ROOT/app/src/main/jniLibs/arm64-v8a"
WORK="${FFMPEG_WORK:-$HOME/.cache/cloudroll-ffmpeg}"
CACHED="$WORK/out/libffmpegJNI.so"
API=29
FFMPEG_BRANCH="release/6.0"
DECODERS=(ac3 eac3 dca mlp truehd flac alac mp3 vorbis opus amrnb amrwb pcm_mulaw pcm_alaw)

if [[ -f "$CACHED" ]]; then
  mkdir -p "$OUT_DIR"
  cp "$CACHED" "$OUT_DIR/libffmpegJNI.so"
  echo "FFmpeg sound decoder taken from the cache."
  exit 0
fi

NDK="${ANDROID_NDK_LATEST_HOME:-${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-${ANDROID_NDK:-}}}}"
if [[ -z "$NDK" || ! -d "$NDK" ]]; then
  echo "No Android NDK found; building without the FFmpeg sound decoder."
  exit 1
fi
TC="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
echo "NDK: $NDK"

mkdir -p "$WORK"
cd "$WORK"
if [[ ! -d ffmpeg ]]; then
  git clone --depth 1 --branch "$FFMPEG_BRANCH" https://github.com/FFmpeg/FFmpeg ffmpeg
fi

cd ffmpeg
ENABLE=()
for d in "${DECODERS[@]}"; do ENABLE+=("--enable-decoder=$d"); done
./configure \
  --libdir=android-libs/arm64-v8a \
  --arch=aarch64 \
  --cpu=armv8-a \
  --cross-prefix="$TC/aarch64-linux-android$API-" \
  --nm="$TC/llvm-nm" \
  --ar="$TC/llvm-ar" \
  --ranlib="$TC/llvm-ranlib" \
  --strip="$TC/llvm-strip" \
  --target-os=android \
  --enable-static \
  --disable-shared \
  --disable-doc \
  --disable-programs \
  --disable-everything \
  --disable-avdevice \
  --disable-avformat \
  --disable-swscale \
  --disable-postproc \
  --disable-avfilter \
  --disable-symver \
  --enable-swresample \
  --extra-ldexeflags=-pie \
  --disable-v4l2-m2m \
  --disable-vulkan \
  "${ENABLE[@]}"
make -j"$(nproc)"
make install-libs

# The JNI wrapper, built against the static FFmpeg libraries just made.
BUILD="$WORK/jni"
rm -rf "$BUILD"
mkdir -p "$BUILD/src"
cp "$JNI_SRC/ffmpeg_jni.cc" "$JNI_SRC/CMakeLists.txt" "$BUILD/src/"
ln -s "$WORK/ffmpeg" "$BUILD/src/ffmpeg"
cmake -S "$BUILD/src" -B "$BUILD/out" \
  -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a \
  -DANDROID_PLATFORM="android-$API" \
  -DCMAKE_BUILD_TYPE=Release \
  -DCMAKE_SHARED_LINKER_FLAGS="-Wl,-z,max-page-size=16384"
cmake --build "$BUILD/out" -j"$(nproc)"

SO="$(find "$BUILD/out" -name libffmpegJNI.so | head -n 1)"
if [[ -z "$SO" ]]; then
  echo "The wrapper did not build."
  exit 1
fi
"$TC/llvm-strip" --strip-unneeded "$SO"
mkdir -p "$WORK/out" "$OUT_DIR"
cp "$SO" "$WORK/out/libffmpegJNI.so"
cp "$SO" "$OUT_DIR/libffmpegJNI.so"
ls -l "$OUT_DIR/libffmpegJNI.so"
echo "FFmpeg sound decoder built."
