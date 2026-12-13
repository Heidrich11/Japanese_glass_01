@echo off
REM Rokid Glasses 에 APK 설치 + 덱/오디오/설정 복사 (Windows)
REM 사용: tools\push_to_glasses.bat [apk경로]
set PKG=com.will.jlptglass
set DST=/sdcard/Android/data/%PKG%/files
if not "%~1"=="" adb install -r "%~1"
adb shell mkdir -p %DST%/decks %DST%/audio
for %%f in (out\decks\*.json) do adb push "%%f" %DST%/decks/
if exist out\audio adb push out\audio\. %DST%/audio/
if exist config.json adb push config.json %DST%/config.json
adb shell am start -n %PKG%/.MainActivity
