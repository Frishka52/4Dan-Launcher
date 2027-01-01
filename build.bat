@echo off
setlocal enabledelayedexpansion
cd /d "%~dp0"

if not exist build mkdir build
if exist build\classes rmdir /s /q build\classes
mkdir build\classes

(for /r "src" %%f in (*.java) do (
    set "f=%%f"
    echo "!f:\=/!"
)) > "build\sources.txt"

javac --release 17 -encoding UTF-8 -d "build\classes" @"build\sources.txt"
if errorlevel 1 exit /b 1

if exist resources (
    jar --create --file "build\4DanLauncher.jar" --main-class com.fourdan.launcher.Main -C "build\classes" . -C resources .
) else (
    jar --create --file "build\4DanLauncher.jar" --main-class com.fourdan.launcher.Main -C "build\classes" .
)
if errorlevel 1 exit /b 1

echo Built build\4DanLauncher.jar
endlocal
