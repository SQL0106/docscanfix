#!/bin/bash
# 装到手机并重启目标应用（不重启手机、不碰 LSPosed 配置库）
set -e
cd "$(dirname "$0")"

PKG=io.github.sql0106.docscanfix
TARGET=com.coloros.ocrscanner

APK="$(ls -1 docscanfix-*-universal.apk 2>/dev/null | sort -V | tail -1)"
[ -n "$APK" ] || { echo "先跑 ./build.sh 产出 APK"; exit 1; }
echo "安装 $APK"

if command -v adb >/dev/null 2>&1 && [ -n "$(adb devices | sed -n '2p')" ]; then
  adb install -r "$APK" >/dev/null
  adb shell am force-stop "$TARGET" || true
elif command -v rsh >/dev/null 2>&1; then
  cat "$APK" | rsh host-android 'cat > /data/local/tmp/docscanfix.apk'
  rsh host-android "pm install -r /data/local/tmp/docscanfix.apk && rm -f /data/local/tmp/docscanfix.apk"
  rsh host-android "am force-stop $TARGET" || true
else
  echo "既没有 adb 也没有 rsh，手动安装：$APK"
  exit 1
fi

echo "装好了。到 LSPosed 里启用「文档扫描修复」并勾选 $TARGET（需显示系统应用），然后 ./check.sh 看日志。"
