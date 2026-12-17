#!/bin/sh
set -eu
cd "$(dirname "$0")"
mkdir -p build/classes
javac --release 25 -encoding UTF-8 -d build/classes src/*.java
jar --create --file nakamaru.jar --main-class Nakamaru -C build/classes .
