@echo off
cd /d "%~dp0"
if not exist build\classes mkdir build\classes
javac --release 25 -encoding UTF-8 -cp "lib\*" -d build\classes src\*.java || exit /b 1
pushd build\classes
for %%f in (..\..\lib\*.jar) do jar xf "%%f" org META-INF/LICENSE.txt
popd
jar --create --file nakamaru.jar --main-class Nakamaru -C build\classes .
