#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"/..
export PATH="$PWD/tools/pip/cmake/data/bin:$PWD/tools/pip/bin:$PATH"
abi=${1:-arm64-v8a}
cfg=()
if [[ "$abi" != host ]];then
 cfg+=(-DCMAKE_TOOLCHAIN_FILE="$PWD/tools/android-ndk-r28c/build/cmake/android.toolchain.cmake" -DANDROID_ABI="$abi" -DANDROID_PLATFORM=android-26 -DANDROID_STL=c++_static -DGGML_NATIVE=OFF)
fi
out=build/$abi/llm19
cmake -S tools/llama -B "$out" -G Ninja "${cfg[@]}" -DCMAKE_BUILD_TYPE=Release -DCMAKE_POSITION_INDEPENDENT_CODE=ON -DBUILD_SHARED_LIBS=OFF -DGGML_OPENMP=OFF -DGGML_LLAMAFILE=OFF -DLLAMA_BUILD_TESTS=OFF -DLLAMA_BUILD_TOOLS=OFF -DLLAMA_BUILD_EXAMPLES=OFF -DLLAMA_BUILD_APP=OFF -DLLAMA_BUILD_SERVER=OFF -DLLAMA_BUILD_COMMON=OFF -DGGML_CCACHE=OFF -DCMAKE_POLICY_VERSION_MINIMUM=3.5
cmake --build "$out" --target llama --parallel "${JOBS:-5}"
cxx=g++
flags=(-Ibuild/jni -pthread)
if [[ "$abi" != host ]];then
 case "$abi" in
 arm64-v8a) triple=aarch64;;
 x86_64) triple=x86_64;;
 *) exit 1;;
 esac
 cxx="$PWD/tools/android-ndk-r28c/toolchains/llvm/prebuilt/linux-x86_64/bin/$triple-linux-android26-clang++"
 flags=(-static-libstdc++ -llog -Wl,-z,max-page-size=16384)
 if [[ "$abi" == arm64-v8a ]];then flags+=(project/probe.cpp);fi
fi
"$cxx" -O2 -fPIC -shared -std=c++17 -fvisibility=hidden -Itools/llama/include -Itools/llama/ggml/include project/jni/llama_moa.cpp -Wl,--start-group "$out/src/libllama.a" "$out"/ggml/src/libggml*.a -Wl,--end-group -lm -ldl "${flags[@]}" -Wl,--exclude-libs,ALL -Wl,--gc-sections -Wl,--no-undefined -Wl,-soname,libmoallm.so -o "build/$abi/libmoallm.so"
