#!/bin/bash
set -eu
cd "$(dirname "$0")"/..
mkdir -p build/qa
java -m jdk.compiler/com.sun.tools.javac.Main -d build/qa project/src/kr/moa/cine/{AudioVad,SceneBuilder,Transfer,MediaId,SubtitleTimeline,Engine,DecodePolicy,Subs,Japanese,JaKoPhrases,Speech,Sentences,CaptionStatus,Estimate}.java project/test/*.java
java -cp build/qa kr.moa.cine.SubsTest
java -cp build/qa kr.moa.cine.Regression
java -ea -cp build/qa kr.moa.cine.CacheTest
java -ea -cp build/qa kr.moa.cine.SceneTest
mkdir -p build/onnx-qa
if [[ ! -s build/onnx-qa/json.jar ]];then curl -fLsS https://repo.maven.apache.org/maven2/org/json/json/20240303/json-20240303.jar -o build/onnx-qa/json.jar;fi
echo "3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed  build/onnx-qa/json.jar" | sha256sum -c -
python3 project/test/translator-test.py
bash project/test/sim/regress.sh
if [[ -f build/onnx-qa/ort.jar ]];then bash project/test/onnx/test.sh quick;fi
if [[ "${1:-}" == full ]];then
 bash project/engines.sh host
 bash project/link.sh host
 java -Djava.library.path=build/host -cp build/qa kr.moa.cine.VadHost < project/assets/japanese.mp4
 java -Djava.library.path=build/host -cp build/qa kr.moa.cine.RelayTest downloads/ggml-base-q5_1.bin < project/assets/japanese.mp4
 java -Djava.library.path=build/host -cp build/qa kr.moa.cine.Conversation downloads/ggml-base-q5_1.bin live/ja < project/assets/japanese.mp4
 java -Djava.library.path=build/host -cp build/qa kr.moa.cine.Conversation downloads/ggml-base-q5_1.bin ja < project/assets/japanese.mp4
 for mode in "" cancel; do java -Djava.library.path=build/host -cp build/qa kr.moa.cine.LiveTest downloads/ggml-base-q5_1.bin $mode < project/assets/japanese.mp4; done
 java -Djava.library.path=build/host -cp build/qa kr.moa.cine.Recognize downloads/ggml-base-q5_1.bin auto 0 0 < project/assets/sample.mp4
 java -Djava.library.path=build/host -cp build/qa kr.moa.cine.CaptionRoundTrip downloads/ggml-base-q5_1.bin < project/assets/sample.mp4
fi
