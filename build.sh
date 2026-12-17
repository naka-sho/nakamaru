#!/bin/sh
set -eu
cd "$(dirname "$0")"
mkdir -p build/classes
javac --release 25 -encoding UTF-8 -cp "lib/*" -d build/classes src/*.java
for dep in lib/*.jar; do (cd build/classes && jar xf "../../$dep" org META-INF/LICENSE.txt); done
jar --create --file nakamaru.jar --main-class Nakamaru -C build/classes .
