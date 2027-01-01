#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
rm -rf build/test-classes
mkdir -p build/test-classes
find src test -name '*.java' -print > build/test-sources.txt
javac --release 17 -encoding UTF-8 -d build/test-classes @build/test-sources.txt
java -Djava.awt.headless=true -cp build/test-classes:resources com.fourdan.launcher.SelfTest
