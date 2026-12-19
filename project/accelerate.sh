#!/bin/bash
set -e
cd "$(dirname "$0")"/..
export PATH="$PWD/tools/pip/cmake/data/bin:$PWD/tools/pip/bin:$PATH"
NDK=$PWD/tools/android-ndk-r28c
O=$PWD/build/arm64-v8a
"$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android26-clang++" -Os -fPIC -static-libstdc++ -Wl,-z,max-page-size=16384 -shared project/probe.cpp -o "$O/libmoaprobe.so"
cmake -S tools/whisper.cpp-1.7.6 -B "$O/fast" -G Ninja -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-26 -DANDROID_STL=c++_static -DCMAKE_BUILD_TYPE=Release -DCMAKE_POSITION_INDEPENDENT_CODE=ON -DBUILD_SHARED_LIBS=OFF -DWHISPER_BUILD_EXAMPLES=OFF -DWHISPER_BUILD_TESTS=OFF -DWHISPER_BUILD_SERVER=OFF -DGGML_OPENMP=OFF -DGGML_NATIVE=OFF -DGGML_CPU_ARM_ARCH=armv8.2-a+fp16+dotprod -DCMAKE_POLICY_VERSION_MINIMUM=3.5
cmake --build "$O/fast" --parallel 4
FAST=fast SO=libmoafast bash project/link.sh arm64-v8a
