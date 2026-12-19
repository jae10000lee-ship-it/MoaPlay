#!/bin/bash
set -eu
cd "$(dirname "$0")"/..
mkdir -p build/qa
java -m jdk.compiler/com.sun.tools.javac.Main -d build/qa project/src/kr/moa/cine/{Engine,Subs,Japanese,JaKoPhrases,Speech,Sentences,CaptionStatus,Estimate}.java project/test/*.java
java -cp build/qa kr.moa.cine.SubsTest
java -cp build/qa kr.moa.cine.Regression
python3 project/test/translator-test.py
if [[ "${1:-}" == full ]];then
 bash project/engines.sh host
 bash project/link.sh host
 java -Djava.library.path=build/host -cp build/qa kr.moa.cine.Conversation downloads/ggml-base-q5_1.bin live/ja < project/assets/japanese.mp4
 for mode in "" cancel; do java -Djava.library.path=build/host -cp build/qa kr.moa.cine.LiveTest downloads/ggml-base-q5_1.bin $mode < project/assets/japanese.mp4; done
 java -Djava.library.path=build/host -cp build/qa kr.moa.cine.Recognize downloads/ggml-base-q5_1.bin auto 0 0 < project/assets/sample.mp4
 java -Djava.library.path=build/host -cp build/qa kr.moa.cine.CaptionRoundTrip downloads/ggml-base-q5_1.bin < project/assets/sample.mp4
fi
