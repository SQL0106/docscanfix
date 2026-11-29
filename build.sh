#!/bin/bash
# 手工打包 docscanfix（不用 gradle / 不在本地跑，CI 里执行）
# 依赖：JDK、Android SDK（cmdline-tools 的 r8.jar + platforms/android-XX/android.jar）
#       aapt / zipalign / apksigner（系统包优先，找不到再用 SDK build-tools）
set -e
cd "$(dirname "$0")"

SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/android-sdk/sdk}}"
BT="$(ls -d "$SDK"/build-tools/* 2>/dev/null | sort -V | tail -1 || true)"

pick() {
  local name="$1" cand
  shift
  if command -v "$name" >/dev/null 2>&1; then
    echo "$(command -v "$name")"
    return 0
  fi
  for cand in "$@"; do
    [ -x "$cand" ] && echo "$cand" && return 0
  done
  return 1
}

AAPT="$(pick aapt "$BT/aapt" || true)"
ZIPALIGN="$(pick zipalign "$BT/zipalign" || true)"
APKSIGNER="$(pick apksigner "$BT/apksigner" || true)"
[ -n "$AAPT" ] || { echo "aapt 未找到"; exit 1; }
[ -n "$ZIPALIGN" ] || { echo "zipalign 未找到"; exit 1; }
[ -n "$APKSIGNER" ] || { echo "apksigner 未找到"; exit 1; }

rm -rf build
mkdir -p build/classes build/dex build/pkg build/jarcheck

VER="$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' AndroidManifest.xml | head -1)"
[ -n "$VER" ] || { echo "读不到 versionName"; exit 1; }
OUT="docscanfix-${VER}-universal.apk"

# 冒烟清单：验证 android.jar 能被 aapt 真正解析
cat > build/jarcheck/AndroidManifest.xml <<'XML'
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="smoke.test">
    <uses-sdk android:minSdkVersion="24" android:targetSdkVersion="36" />
</manifest>
XML

jar_ok() {
  local jar="$1" size
  [ -f "$jar" ] || return 1
  size="$(stat -c%s "$jar" 2>/dev/null || echo 0)"
  [ "$size" -ge 20000000 ] || return 1
  "$AAPT" package -f -M build/jarcheck/AndroidManifest.xml -I "$jar" -F build/jarcheck/smoke.apk >/dev/null 2>&1
}

JAR=""
for cand in $(ls "$SDK"/platforms/*/android.jar 2>/dev/null | sort -V -r); do
  if jar_ok "$cand"; then JAR="$cand"; break; fi
  echo "跳过不可用的 android.jar: $cand ($(stat -c%s "$cand" 2>/dev/null || echo 0) bytes)" >&2
done
[ -n "$JAR" ] || { echo "没有可用的 android.jar（\$SDK/platforms/*/android.jar）"; exit 1; }

# d8：优先 cmdline-tools 自带的 r8.jar
R8="$(ls "$SDK"/cmdline-tools/*/lib/r8.jar 2>/dev/null | sort -V | tail -1 || true)"
if [ -n "$R8" ]; then
  D8_CMD=(java -cp "$R8" com.android.tools.r8.D8)
elif [ -n "$BT" ] && [ -f "$BT/lib/d8.jar" ]; then
  D8_CMD=(java -cp "$BT/lib/d8.jar" com.android.tools.r8.D8)
else
  echo "d8/r8.jar 未找到"; exit 1
fi

echo "SDK=$SDK"
echo "android.jar=$JAR ($(stat -c%s "$JAR") bytes)"
echo "aapt=$AAPT"
echo "zipalign=$ZIPALIGN"
echo "apksigner=$APKSIGNER"

# 1. 模块源码（libxposed API 102 仅编译期依赖，运行期由框架提供）
API_JAR="libs/libxposed-api-102.jar"
[ -f "$API_JAR" ] || { echo "缺少 $API_JAR"; exit 1; }
javac --release 17 -Xlint:-options -nowarn -d build/classes -cp "$API_JAR:$JAR" \
    $(find src -name '*.java')

# 2. dex
"${D8_CMD[@]}" --min-api 24 --release --lib "$JAR" --lib "$API_JAR" \
    --output build/dex $(find build/classes -name '*.class')

# 3. 清单/资源
"$AAPT" package -f -M AndroidManifest.xml -S res -I "$JAR" -F build/base.apk

# 4. 合入 dex + 现代 Xposed 元数据（入口/作用域/配置）
cp build/dex/classes.dex build/pkg/
cp -r module/META-INF build/pkg/
( cd build/pkg && zip -q -X -r ../base.apk classes.dex META-INF )

# 5. 对齐 + 签名
"$ZIPALIGN" -f -p 4 build/base.apk build/aligned.apk
KS="$PWD/docscanfix.keystore"
if [ ! -f "$KS" ]; then
  keytool -genkeypair -keystore "$KS" -alias docscanfix -keyalg RSA -keysize 2048 \
    -validity 10000 -storepass docscanfix -keypass docscanfix \
    -dname "CN=docscanfix, O=sql0106, C=CN" >/dev/null 2>&1
  echo "keystore created: $KS"
fi

"$APKSIGNER" sign --ks "$KS" --ks-pass pass:docscanfix --key-pass pass:docscanfix \
    --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
    --out "$OUT" build/aligned.apk
"$APKSIGNER" verify --print-certs "$OUT" | head -3

cp -f "$OUT" docscanfix.apk
ls -l "$OUT"
echo BUILD_OK
