#!/bin/bash
# Prepare the SDK and redistributable third-party dependencies in a fresh working directory.
set -euo pipefail
cd "$(dirname "$0")"/..
mkdir -p tools downloads build build/jni
download() {
 local dest="downloads/$1"
 if [ ! -s "$dest" ]; then
   curl -fL --retry 2 -o "$dest.part" "$2"
   mv "$dest.part" "$dest"
 fi
}
unpackSdk(){
 if [ ! -d "tools/$1" ];then
    download "$2.zip" "https://dl.google.com/android/repository/$2.zip"
    unzip -qo "downloads/$2.zip" -d tools
 fi
}
unpackSdk android-35 platform-35_r02
unpackSdk android-15 build-tools_r35_linux
unpackSdk android-ndk-r28c android-ndk-r28c-linux
download vlc.aar https://repo.maven.apache.org/maven2/org/videolan/android/libvlc-all/3.7.5/libvlc-all-3.7.5.aar
download ffmpeg.tar.xz https://ffmpeg.org/releases/ffmpeg-7.1.3.tar.xz
download whisper.tgz https://codeload.github.com/ggml-org/whisper.cpp/tar.gz/refs/tags/v1.7.6
download ggml-base-q5_1.bin https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-base-q5_1.bin
download ort.aar https://repo.maven.apache.org/maven2/com/microsoft/onnxruntime/onnxruntime-android/1.22.0/onnxruntime-android-1.22.0.aar
download ort-LICENSE https://raw.githubusercontent.com/microsoft/onnxruntime/v1.22.0/LICENSE
download ort-ThirdPartyNotices.txt https://raw.githubusercontent.com/microsoft/onnxruntime/v1.22.0/ThirdPartyNotices.txt
download llama19.tgz https://codeload.github.com/ggml-org/llama.cpp/tar.gz/7b923e60af99239b876f33c192b736623ab573cf
download mecab.tgz https://deb.debian.org/debian/pool/main/m/mecab/mecab_0.996.orig.tar.gz
(cd downloads && sha256sum -c ../project/dependencies.sha256)
unzip -qo downloads/ort.aar -d tools/ort
mkdir -p tools/llama
tar xzf downloads/llama19.tgz -C tools/llama --strip-components=1
tar xzf downloads/mecab.tgz -C tools
unzip -qo downloads/vlc.aar -d tools/vlc
tar xf downloads/ffmpeg.tar.xz -C tools
tar xzf downloads/whisper.tgz -C tools
cp tools/android-ndk-r28c/toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr/include/jni.h build/jni/
if ! command -v cmake >/dev/null || ! command -v ninja >/dev/null;then
 python3 -m pip install --target tools/pip cmake ninja
fi
