#!/bin/bash
# Regression tests for the fixes after 1.9.9. usage: regress.sh [part of a test name]
set -eu
export LC_ALL=C.UTF-8
cd "$(dirname "$0")"/../../..
O=build/regress project/test/sim/sim.sh compile
java -cp "build/regress/out:build/onnx-qa/json.jar:build/sqlite.jar" kr.moa.cine.Regress "$@"
