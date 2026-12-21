#!/usr/bin/env bash
set -eu
test_dir=$(cd "$(dirname "$0")" && pwd)
src="$test_dir/../../main/cpp"
mkdir -p "$test_dir/../../../build/native-tests"
cd "$test_dir/../../../build/native-tests"
cc -O2 -I"$src/rnnoise/include" -I"$src/rnnoise/src" -c "$src"/rnnoise/src/*.c
c++ -std=c++17 -O2 -I"$JAVA_HOME/include" -I"$JAVA_HOME/include/linux" -I"$src" -I"$src/rnnoise/include" \
  "$src/auto_voice.cpp" "$test_dir/auto_voice_test.cpp" ./*.o -o check-voice
./check-voice
