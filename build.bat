@echo off
setlocal
cd /d "%~dp0"

if exist build\classes rmdir /s /q build\classes
if not exist build mkdir build
mkdir build\classes

javac --release 17 -encoding UTF-8 -d build\classes "src\com\fourdan\launcher\*.java"
if errorlevel 1 exit /b 1

jar --create --file build\4DanLauncher.jar --main-class com.fourdan.launcher.Main -C build\classes . -C resources .
if errorlevel 1 exit /b 1

echo Built build\4DanLauncher.jar
pause