#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
rm -rf build/classes
mkdir -p build/classes
find src -name '*.java' -print > build/sources.txt
javac --release 17 -encoding UTF-8 -d build/classes @build/sources.txt
jar --create --file build/4DanLauncher.jar --main-class com.fourdan.launcher.Main -C build/classes . -C resources .
echo "Built build/4DanLauncher.jar"
