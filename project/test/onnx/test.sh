#!/bin/bash
set -eu
cd "$(dirname "$0")"/../../..
mkdir -p build/onnx-qa
D=build/onnx-qa
if [[ ! -e $D/ort.jar ]]; then curl -fLsS https://repo.maven.apache.org/maven2/com/microsoft/onnxruntime/onnxruntime/1.22.0/onnxruntime-1.22.0.jar -o $D/ort.jar; fi
if [[ ! -e $D/json.jar ]]; then curl -fLsS https://repo.maven.apache.org/maven2/org/json/json/20240303/json-20240303.jar -o $D/json.jar; fi
echo "41bb3b51b6a2e489cd39f538d5a1c74e4333845ab1ccad63e752b6f19ebeee45  $D/ort.jar" | sha256sum -c -
echo "3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed  $D/json.jar" | sha256sum -c -
bash project/morph.sh host
CL=$D/ort.jar:$D/json.jar:$D
python3 project/test/onnx/keys197.py
java -m jdk.compiler/com.sun.tools.javac.Main -cp "$CL:tools/android-35/android.jar:$(echo build/ml/out/*.jar | tr ' ' ':')" -d "$D" project/src/kr/moa/cine/{Tick,Lang,SyncGate,Indicator,Scenes,Limits,ChainRouter,DeadlineRouter,StoryState,SceneBuilder,SubtitleTimeline,Engine,Lookahead,CostMeter,OnlineTranslator,GeminiStream,SenseVoice,Prompts,LlamaPack,LlamaTranslator,DecodePolicy,TranslationLog,TextTranslator,JaKo*,CaptionTranslator,MlKitTranslator,Subs,Speech,Sentences,Japanese}.java build/onnx-qa/OnlineKey.java project/test/onnx/*.java
run_java(){ java -Djava.library.path=build/host -cp "$CL" "kr.moa.cine.$@"; }
pack=${1:-build/onnx-qa/pack}
if [[ "$pack" != quick && ! -f "$pack/ready" ]];then run_java Install "$pack";fi
shift || true
if [[ -n "${SENSE_DIR:-}" ]];then for mode in "" batch;do run_java SenseTest "$SENSE_DIR" $mode < project/assets/japanese.mp4;done;fi
python3 project/test/onnx/reuse.py "$CL"
run_java NetworkTest
run_java RoutingTest
run_java OrderTest
run_java SceneApiTest
run_java SceneFlow
run_java StatusTest
if [[ "$pack" == quick ]];then exit 0;fi
python3 -c 'import wave,sys; f=wave.open(sys.argv[1],"wb"); f.setparams((1,2,16000,0,"NONE","")); f.writeframes(bytes(32000*40)); f.close()' "$D/silence.wav"
run_java SilenceTest < "$D/silence.wav"
run_java AudioTest < project/assets/japanese.mp4
run_java Faults "$pack"
if [[ -n "${SENSE_DIR:-}" ]];then
    run_java Direct "$pack" sense-ja sense-batch "$SENSE_DIR" < project/assets/japanese.mp4
fi
if [[ -n "${HY_DIR:-}" ]];then
    bash project/llama.sh host
    run_java HyTest "$HY_DIR"
fi
for f in project/assets/japanese.mp4 "$@";do
 for mode in live preview full;do
    echo "CASE $f $mode"
    run_java Direct "$pack" downloads/ggml-small-q5_1.bin "$mode" < "$f"
 done
done
