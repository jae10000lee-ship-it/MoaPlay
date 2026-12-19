#!/bin/bash
set -eu
cd "$(dirname "$0")"/..
ABI=${1:-arm64-v8a}
O=$PWD/build/$ABI
BIN=$PWD/tools/android-ndk-r28c/toolchains/llvm/prebuilt/linux-x86_64/bin
case "$ABI" in
arm64-v8a) CXX=$BIN/aarch64-linux-android26-clang++;;
x86_64) CXX=$BIN/x86_64-linux-android26-clang++;;
host) CXX=g++; export CPLUS_INCLUDE_PATH=$PWD/tools/android-ndk-r28c/toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr/include-disabled;;
esac
FLAGS=()
if [[ "$ABI" != host ]]; then
 FLAGS+=(-static-libstdc++ -llog -Wl,-z,max-page-size=16384)
else
 FLAGS+=(-I"$PWD/build/jni" -pthread)
fi
"$CXX" -std=c++17 -fPIC -fvisibility=hidden -ffunction-sections -fdata-sections -O2 -shared project/captions.cpp -Itools/whisper.cpp-1.7.6/include -Itools/whisper.cpp-1.7.6/ggml/include -I"$O/libs/include" -L"$O/libs/lib" -L"$O/${FAST:-w}/src" -L"$O/${FAST:-w}/ggml/src" -Wl,--start-group -lavformat -lavcodec -lswresample -lavutil -lwhisper -lggml -lggml-cpu -lggml-base -Wl,--end-group -lm -ldl -Wl,--gc-sections -Wl,--exclude-libs,ALL -Wl,--no-undefined -Wl,-soname,${SO:-libmoacaption}.so "${FLAGS[@]}" -o "$O/${SO:-libmoacaption}.so"
if [ "$ABI" != host ]; then
 "$BIN/llvm-strip" --strip-unneeded "$O/${SO:-libmoacaption}.so"
fi
