@echo off
cd /d "%~dp0"
if not exist build\classes mkdir build\classes
javac --release 25 -encoding UTF-8 -d build\classes src\*.java || exit /b 1
jar --create --file nakamaru.jar --main-class Nakamaru -C build\classes .
