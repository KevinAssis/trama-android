#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
out=build/model-test
mkdir -p "$out"
javac --release 11 -encoding UTF-8 -d "$out" \
  src/dev/trama/ime/{Usage,Lexicon,Predictor,Layouts,GestureLayout,Capitalization,KeyboardDimensions,CornerAction,UpdateRelease,TraceSelection,AdaptiveStroke,Deletion,Corners}.java tests/ModelTest.java
java -cp "$out" dev.trama.ime.ModelTest
