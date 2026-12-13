#!/usr/bin/env bash
# Rokid Glasses 에 APK 설치 + 덱/오디오/설정 복사 (macOS/Linux)
# 사용: tools/push_to_glasses.sh [apk경로]
set -e
PKG=com.will.jlptglass
DST=/sdcard/Android/data/$PKG/files
[ -n "$1" ] && adb install -r "$1"
adb shell mkdir -p $DST/decks $DST/audio
for f in out/decks/*.json; do adb push "$f" $DST/decks/; done
[ -d out/audio ] && adb push out/audio/. $DST/audio/
[ -f config.json ] && adb push config.json $DST/config.json
adb shell am start -n $PKG/.MainActivity
