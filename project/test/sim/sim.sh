#!/bin/bash
# Host simulation, or only its build. usage: sim.sh <current|baseline|compile|repro> [scenario ...]
set -eu
export LC_ALL=C.UTF-8
cd "$(dirname "$0")"/../../..
which=$1;shift
O=${O:-build/sim-$which};rm -rf "$O";mkdir -p $O/src $O/gen build/onnx-qa
J=build/onnx-qa/json.jar:build/sqlite.jar
M=https://repo.maven.apache.org/maven2
[[ -s build/onnx-qa/json.jar ]] || curl -fLsS $M/org/json/json/20240303/json-20240303.jar -o build/onnx-qa/json.jar
[[ -s build/sqlite.jar ]] || curl -fLsS $M/org/xerial/sqlite-jdbc/3.42.0.0/sqlite-jdbc-3.42.0.0.jar -o build/sqlite.jar
sha256sum -c --quiet - <<'H'
3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed  build/onnx-qa/json.jar
53174d76087bb73cc29db9c02766fb921fd7fc652f7952f3609e0018e3dd5ded  build/sqlite.jar
H
S=project/src/kr/moa/cine
if [[ $which == baseline || $which == repro ]];then
 mkdir -p $O/orig;git archive a09baa34dc40f35ad75e7a39e6d2af904815f79f $S | tar x -C $O/orig;S=$O/orig/$S
 python3 -I project/test/sim/host.py $S $O/gen baseline;glue=baseline
else
 python3 -I project/test/sim/host.py $S $O/gen;glue=current
 python3 project/test/onnx/keys197.py;cp build/onnx-qa/OnlineKey.java $O/gen/
fi
for f in Scenes ChainRouter DeadlineRouter OnlineTranslator Tick Lang SyncGate Limits StoryState SceneBuilder SubtitleTimeline CostMeter Prompts TextTranslator JaKoPhrases CaptionTranslator Subs Speech Sentences Japanese TranslationLog;do
 if [[ ! -f $O/gen/$f.java && -f $S/$f.java ]];then cp $S/$f.java $O/src/;fi
done
cat > $O/src/Doubles.java <<'J'
package kr.moa.cine;
class MlKitTranslator implements TextTranslator{MlKitTranslator(String t,CaptionTranslator.Status s,CaptionTranslator.Cancel c,boolean l){} public String translate(String l,String s){return null;} public void close(){}}
J
java -m jdk.compiler/com.sun.tools.javac.Main -nowarn -Xlint:none -cp "$J" -d $O/out $O/src/*.java $O/gen/*.java project/test/sim/*.java project/test/sim/$glue/*.java 2>&1 | grep -v '^Picked\|^Note' || true
if [[ $which == compile ]];then exit 0;fi
if [[ $which == repro ]];then exec java -cp "$O/out:$J" kr.moa.cine.Repro;fi
export CP="$O/out:$J"
# mostly sleeping; keep spare cores for the virtual clock
grep -v '^#' project/test/sim/scenarios.txt | { if [[ $# -gt 0 ]];then grep -E "$(IFS='|';echo "$*")";else cat;fi; } | xargs -P 8 -d '\n' -I{} bash -c 'java -cp "$CP" kr.moa.cine.LiveSim {} 2>&1 | grep -v "^Picked"' | sort
