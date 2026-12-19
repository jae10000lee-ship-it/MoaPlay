#!/bin/bash
set -eu
cd "$(dirname "$0")"/..
ABI=${1:-arm64-v8a}
BIN=$PWD/tools/android-ndk-r28c/toolchains/llvm/prebuilt/linux-x86_64/bin
S=tools/mecab-0.996/src
OUT=build/$ABI/libmoamorph.so
mkdir -p build/"$ABI"
args=(-static-libstdc++ -Wl,-z,max-page-size=16384)
case "$ABI" in
 arm64-v8a) CXX=$BIN/aarch64-linux-android26-clang++;;
 x86_64) CXX=$BIN/x86_64-linux-android26-clang++;;
 host) CXX=g++;args=(-pthread -Ibuild/jni);;
 *) exit 1;;
esac
[[ "$OUT" -nt project/morph.cpp && "$OUT" -nt project/morph.sh && "$OUT" -nt downloads/mecab.tgz ]] && exit 0
"$CXX" -std=c++14 -Os -w -fPIC -shared -ffunction-sections -fdata-sections -fvisibility=hidden -fvisibility-inlines-hidden \
 -DHAVE_{MMAP,UNISTD_H,SYS_MMAN_H,SYS_STAT_H,SYS_TYPES_H,FCNTL_H,STRING_H,DIRENT_H,STDINT_H,PTHREAD_H,LIBPTHREAD,TLS_KEYWORD,GCC_ATOMIC_OPS,GETPAGESIZE}=1 \
 -DSIZEOF_{CHAR=1,SHORT=2,INT=4,LONG=8,LONG_LONG=8,SIZE_T=8} -DVERSION='"0.996"' -DPACKAGE='"mecab"' -DDIC_VERSION=102 -DMECAB_USE_UTF8_ONLY -DMECAB_DEFAULT_RC='"/dev/null"' \
 -I"$S" project/morph.cpp "$S"/{libmecab,viterbi,tagger,utils,iconv_utils,dictionary_rewriter,connector,nbest_generator,writer,string_buffer,param,tokenizer,char_property,dictionary,feature_index,lbfgs,learner_tagger,learner,context_id}.cpp \
 -Wl,--gc-sections -Wl,--no-undefined -Wl,--exclude-libs,ALL -Wl,-soname,libmoamorph.so "${args[@]}" -o "$OUT"
