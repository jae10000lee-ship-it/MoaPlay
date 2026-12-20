#!/bin/bash
set -eu
cd "$(dirname "$0")"/..
if [[ ! -s build/owner.p12 || ! -s build/store.pass ]];then
 echo 'ERROR 기존 서명키 복원 필요' >&2
 exit 3
fi
ABI=${1:-arm64-v8a}
T=$PWD/tools/android-15
API=$PWD/tools/android-35/android.jar
B=$PWD/build/pkg-$ABI
AAR=$PWD/tools/vlc
ML=$PWD/build/ml/out
ORT=$PWD/tools/ort
(cd downloads && sha256sum -c ../project/dependencies.sha256)
bash project/morph.sh "$ABI"
bash project/llama.sh "$ABI"
python3 project/ml.py
test -f "$ML/translate.jar"
mkdir -p "$B"/{gen,dex,java,lib/$ABI,assets}
"$T/aapt2" compile --dir project/res -o "$B/res.zip"
"$T/aapt2" compile --dir "$AAR/res" -o "$B/vlc.zip"
RES=()
for folder in "$ML"/*/res;do
 name=$(basename "$(dirname "$folder")")
 "$T/aapt2" compile --dir "$folder" -o "$B/$name.zip"
 RES+=(-R "$B/$name.zip")
done
"$T/aapt2" link --auto-add-overlay -I "$API" --manifest project/AndroidManifest.xml --java "$B/gen" --extra-packages org.videolan:com.google.mlkit.nl.translate:com.google.android.gms.common:com.google.android.gms.base:androidx.core:androidx.lifecycle.runtime --min-sdk-version 26 --target-sdk-version 35 -o "$B/res.apk" "$B/res.zip" "$B/vlc.zip" "${RES[@]}"
java -m jdk.compiler/com.sun.tools.javac.Main -source 8 -target 8 -Xlint:-options -encoding UTF-8 -cp "$API:$AAR/classes.jar:$ORT/classes.jar:$(echo "$ML"/*.jar | tr " " ":")" -d "$B/java" $(find project/src "$B/gen" -name '*.java')
java -m jdk.jartool/sun.tools.jar.Main --create --file "$B/app.jar" -C "$B/java" .
"$T/d8" --min-api 26 --release --lib "$API" --output "$B/dex" "$AAR/classes.jar" "$ORT/classes.jar" "$B/app.jar" "$ML"/*.jar
cp "$ORT/jni/$ABI"/*.so "$ML/translate/jni/$ABI"/*.so "$AAR/jni/$ABI"/*.so build/$ABI/*.so "$B/lib/$ABI/"
rm -f "$B/lib/$ABI/libmoaprobe.so"
tools/android-ndk-r28c/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip --strip-unneeded "$B/lib/$ABI/"*.so
cp project/assets/* downloads/ggml-base-q5_1.bin "$B/assets/"
cat tools/llama/LICENSE downloads/ort-LICENSE downloads/ort-ThirdPartyNotices.txt tools/mecab-0.996/BSD "$ML"/*/third_party_licenses.txt > "$B/assets/SDK-LICENSES.txt"
cp "$B/res.apk" "$B/raw.apk"
python3 - "$ML" "$B/raw.apk" <<'PACK'
from pathlib import Path
import sys,zipfile
with zipfile.ZipFile(sys.argv[2],"a") as out:
 for jar in Path(sys.argv[1]).glob("*.jar"):
  with zipfile.ZipFile(jar) as z:
   for item in z.namelist():
    if item.endswith(".properties") and "/" not in item and item not in out.namelist():
     out.writestr(item,z.read(item))
PACK
(cd "$B/dex" && zip -q "$B/raw.apk" classes*.dex)
(cd "$B" && zip -qr -3 raw.apk lib assets/NOTICES.txt assets/SDK-LICENSES.txt && zip -q -0 raw.apk assets/ggml-base-q5_1.bin assets/sample.mp4 assets/japanese.mp4)
"$T/zipalign" -f -P 16 4 "$B/raw.apk" "$B/aligned.apk"
"$T/apksigner" sign --ks build/owner.p12 --ks-pass file:build/store.pass --v4-signing-enabled false --out "$B/MoaPlay.apk" "$B/aligned.apk"
"$T/zipalign" -c -P 16 4 "$B/MoaPlay.apk"
for so in "$B/lib/$ABI/"*.so;do
 tools/android-ndk-r28c/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf -lW "$so" | python3 -c 'import sys; a=[int(s.split()[-1],16) for s in sys.stdin if s.strip().startswith("LOAD ")]; assert a and min(a)>=16384,sys.argv[1]; print("16K ELF",sys.argv[1])' "$so"
done
cert=$("$T/apksigner" verify --verbose --print-certs "$B/MoaPlay.apk") || exit 4
echo "$cert"
grep -Fxq 'Signer #1 certificate SHA-256 digest: 8746eb4802fbce55834eee940acfb6b2e1d185ab9ed8b352306a7c836bd19c29' <<< "$cert" || { rm -f "$B/MoaPlay.apk"; exit 4; }
"$T/aapt" dump badging "$B/MoaPlay.apk" | grep -E '^package:|^sdkVersion|^targetSdk|native-code|application-label:|launchable-activity:'
ls -lh "$B/MoaPlay.apk"
