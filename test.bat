@echo off
setlocal
cd /d "%~dp0"
if not exist build mkdir build
if exist build\test-classes rmdir /s /q build\test-classes
mkdir build\test-classes
dir /s /b "src\*.java" "test\*.java" > "build\test-sources.txt"
javac --release 17 -encoding UTF-8 -d "build\test-classes" @"build\test-sources.txt"
if errorlevel 1 exit /b 1
java -Djava.awt.headless=true -cp "build\test-classes;resources" com.fourdan.launcher.SelfTest
if errorlevel 1 exit /b 1
endlocal
