#!/bin/bash
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/.." && pwd)
cd "$ROOT"
export PATH="$ROOT/tools/pip/cmake/data/bin:$ROOT/tools/pip/bin:$PATH"
NDK=$ROOT/tools/android-ndk-r28c
BIN=$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin
ABI=${1:-arm64-v8a}
ARGS=()
if [ "$ABI" == arm64-v8a ]; then
  ARCH=aarch64
elif [ "$ABI" == x86_64 ]; then
  ARCH=x86_64
  ARGS+=(--disable-x86asm)
else
  ARCH=host
  ARGS+=(--disable-x86asm)
fi
OUT=$ROOT/build/$ABI
mkdir -p "$OUT"/{ff,w}
if [ "$ARCH" != host ]; then
  ARGS+=(--arch=$ARCH --target-os=android --enable-cross-compile --sysroot="$BIN/../sysroot" --cc="$BIN/${ARCH}-linux-android26-clang" --cxx="$BIN/${ARCH}-linux-android26-clang++" --nm="$BIN/llvm-nm" --ar="$BIN/llvm-ar" --strip="$BIN/llvm-strip" --ranlib="$BIN/llvm-ranlib")
fi
(
cd "$OUT/ff"
"$ROOT/tools/ffmpeg-7.1.3/configure" "${ARGS[@]}" --disable-everything --enable-small --disable-programs --disable-doc --disable-debug --disable-network --disable-autodetect --disable-avdevice --disable-postproc --disable-avfilter --disable-swscale --enable-pic --enable-static --disable-shared --enable-swresample --enable-avcodec --enable-avformat --enable-protocol=file,fd,pipe --enable-demuxer=mov,matroska,avi,flv,asf,mpegps,mpegts,mpegtsraw,ogg,rm,mp3,ac3,eac3,aac,wav,w64,flac,ape,m4v,aiff,amr,amrnb,amrwb,mpc,mpc8,dts,loas,tta,wv,vc1,mxf,dv,smk,3dostr,amv,msf,ivf,nut,caf,dsf --enable-parser=aac,aac_latm,ac3,dca,flac,mpegaudio,opus,vorbis,mlp,mpeg4video,mpegvideo,h264,hevc,vp9,av1 --enable-decoder=aac,aac_latm,ac3,eac3,ac3_fixed,dca,mlp,truehd,mp1,mp2,mp3,mp3float,mp3adu,opus,vorbis,flac,alac,amrnb,amrwb,wmav1,wmav2,wmapro,wmalossless,wmavoice,cook,ra_144,ra_288,ape,nellymoser,atrac3,atrac3p,speex,tta,mpc7,mpc8,wavpack,'adpcm_*','pcm_*' --extra-cflags="-fPIC -Oz -ffunction-sections -fdata-sections" --prefix="$OUT/libs"
make -j4
make install
) > "$OUT/ff.log" 2>&1 &
pid=$!
CARGS=()
if [ "$ARCH" != host ]; then
  CARGS+=(-DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" -DANDROID_ABI="$ABI" -DANDROID_PLATFORM=android-26 -DANDROID_STL=c++_static)
fi
(
cmake -S tools/whisper.cpp-1.7.6 -B "$OUT/w" -G Ninja "${CARGS[@]}" -DCMAKE_BUILD_TYPE=Release -DCMAKE_POSITION_INDEPENDENT_CODE=ON -DBUILD_SHARED_LIBS=OFF -DWHISPER_BUILD_EXAMPLES=OFF -DWHISPER_BUILD_TESTS=OFF -DWHISPER_BUILD_SERVER=OFF -DGGML_OPENMP=OFF -DGGML_NATIVE=OFF -DGGML_AVX=OFF -DGGML_AVX2=OFF -DGGML_FMA=OFF -DGGML_F16C=OFF -DGGML_BMI2=OFF -DGGML_ACCELERATE=OFF -DGGML_BLAS=OFF -DCMAKE_POLICY_VERSION_MINIMUM=3.5
cmake --build "$OUT/w" --parallel 3
) > "$OUT/whisper.log" 2>&1
wait "$pid"
echo "Ready $ABI"
