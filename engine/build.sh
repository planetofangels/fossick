#!/bin/sh
# Builds libengine.so: Mozilla's translation engine, CLD2 and the zstd decoder.
# Usage: ANDROID_NDK=/path/to/ndk ./build.sh [work folder]
set -e
export CMAKE_POLICY_VERSION_MINIMUM=3.5
here=$(cd "$(dirname "$0")" && pwd)
work=${1:-$here/work}
mkdir -p "$work" && cd "$work"

if [ ! -d moz ]; then
    git clone --filter=blob:none --sparse https://github.com/mozilla/translations moz
    (cd moz && git checkout 69c16b73f5e907466799d79e14b8df2241479c41 && git sparse-checkout set inference
     git submodule update --init --depth 1 inference/3rd_party/ssplit-cpp
     cd inference/marian-fork/src/3rd_party
     git submodule update --init --depth 1 intgemm ruy sentencepiece simd_utils simple-websocket-server)
fi
[ -d cld2 ] || git clone --depth 1 https://github.com/CLD2Owners/cld2
[ -d zstd ] || git clone --depth 1 -b v1.5.7 https://github.com/facebook/zstd
[ -f zstd/build/single_file_libs/zstddeclib.c ] || (cd zstd/build/single_file_libs && sh ./create_single_file_decoder.sh)
grep -q FOSSICK_ENGINE moz/inference/CMakeLists.txt || echo 'add_subdirectory(${FOSSICK_ENGINE} circle)' >> moz/inference/CMakeLists.txt

cmake -S moz/inference -B b -G Ninja -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-30 -DANDROID_STL=c++_static -DCMAKE_BUILD_TYPE=Release \
    -DGIT_SUBMODULE=OFF -DBUILD_ARCH=armv8-a -DSSPLIT_USE_INTERNAL_PCRE2=ON -DCMAKE_POLICY_VERSION_MINIMUM=3.5 \
    -DFOSSICK_ENGINE="$here" -DCLD2_DIR="$work/cld2" -DZSTD_DIR="$work/zstd/build/single_file_libs"
ninja -C b ${JOBS:+-j $JOBS} engine
mkdir -p "$here/../app/src/main/jniLibs/arm64-v8a"
cp b/circle/libengine.so "$here/../app/src/main/jniLibs/arm64-v8a/"
