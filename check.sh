#!/bin/bash
# 查看 DOCSCANFIX 日志
set -e
cd "$(dirname "$0")"

if command -v adb >/dev/null 2>&1 && [ -n "$(adb devices | sed -n '2p')" ]; then
  adb logcat -d -s DOCSCANFIX | tail -60
elif command -v rsh >/dev/null 2>&1; then
  echo "== logcat =="
  rsh host-android 'logcat -d -s DOCSCANFIX | tail -60' || true
  echo "== lspd =="
  rsh host-android 'grep DOCSCANFIX /data/adb/lspd/log/*.log 2>/dev/null | tail -40' || true
else
  echo "没有 adb / rsh"
  exit 1
fi
