#!/usr/bin/env bash
# 不依赖 Gradle：用 Android SDK build-tools + JDK 17 直接编译。
# 需要：ANDROID_SDK_ROOT、platforms/android-34/android.jar、build-tools（aapt2/javac/d8/zipalign/apksigner 或 d8/apksigner 用 SDK 自带）
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
if [ -z "$SDK" ]; then echo "请设置 ANDROID_SDK_ROOT" >&2; exit 1; fi
BT="${BUILD_TOOLS_VERSION:-}"
if [ -z "$BT" ] && [ -d "$SDK/build-tools" ]; then
  BT="$(ls "$SDK/build-tools" 2>/dev/null | sort -V | tail -1)"
fi
AAPT2="${AAPT2:-$SDK/build-tools/$BT/aapt2}"
ANDROID_JAR="${ANDROID_JAR:-$SDK/platforms/android-34/android.jar}"
JAVAC="${JAVAC:-javac}"
D8="${D8:-$SDK/build-tools/$BT/d8}"
ZIPALIGN="${ZIPALIGN:-$SDK/build-tools/$BT/zipalign}"
APKSIGNER="${APKSIGNER:-$SDK/build-tools/$BT/apksigner}"
OUT="${OUT:-build}"

rm -rf "$OUT/classes" "$OUT/dex" "$OUT/gen" "$OUT/res.zip" "$OUT/app.apk" "$OUT/app_dex.apk" "$OUT/app_aligned.apk" "$OUT/antigravity-zh.apk"
mkdir -p "$OUT/classes" "$OUT/dex" "$OUT/gen"

echo "[0/8] validate dict.json"
if command -v python3 >/dev/null 2>&1; then
  python3 tools/validate_dict.py
fi

echo "[1/8] aapt2 compile"
"$AAPT2" compile --dir res -o "$OUT/res.zip"

echo "[2/7] aapt2 link"
"$AAPT2" link -o "$OUT/app.apk" -I "$ANDROID_JAR" --manifest AndroidManifest.xml -A assets \
  --java "$OUT/gen" --min-sdk-version 26 --target-sdk-version 34 "$OUT/res.zip"

echo "[3/7] javac"
CP="$ANDROID_JAR:$(ls libs/*.jar | tr '\n' ':')"
"$JAVAC" -encoding UTF-8 -source 8 -target 8 -classpath "$CP" -d "$OUT/classes" $(find "$OUT/gen" src -name '*.java')

echo "[4/7] d8"
"$D8" --release --min-api 26 --lib "$ANDROID_JAR" --output "$OUT/dex" \
  $(find "$OUT/classes" -name '*.class') libs/*.jar

echo "[5/7] package dex"
python3 - "$OUT" <<'PY'
import sys, os, zipfile
out = sys.argv[1]
src = os.path.join(out, 'app.apk')
dst = os.path.join(out, 'app_dex.apk')
with zipfile.ZipFile(src) as zi, zipfile.ZipFile(dst, 'w', zipfile.ZIP_DEFLATED) as zo:
    for it in zi.infolist():
        zo.writestr(it, zi.read(it.filename))
    zo.write(os.path.join(out, 'dex', 'classes.dex'), 'classes.dex')
PY

echo "[6/7] zipalign"
"$ZIPALIGN" -f -p 4 "$OUT/app_dex.apk" "$OUT/app_aligned.apk"

echo "[7/7] sign"
if [ -n "${SIGN_KEY:-}" ] && [ -n "${SIGN_CERT:-}" ]; then
  "$APKSIGNER" sign --key "$SIGN_KEY" --cert "$SIGN_CERT" \
    --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true \
    --out "$OUT/antigravity-zh.apk" "$OUT/app_aligned.apk"
else
  KS="${KEYSTORE:-$HOME/.android/debug.keystore}"
  if [ ! -f "$KS" ]; then
    cat >&2 <<'MSG'
没有签名密钥。请设置 SIGN_KEY / SIGN_CERT（PEM），或先创建 debug keystore：
  keytool -genkeypair -keystore ~/.android/debug.keystore -alias androiddebugkey \
    -storepass android -keypass android -keyalg RSA -keysize 2048 -validity 10000 \
    -dname 'CN=Android Debug,O=Android,C=US'
MSG
    exit 1
  fi
  "$APKSIGNER" sign --ks "$KS" --ks-pass "pass:${KS_PASS:-android}" \
    --key-pass "pass:${KEY_PASS:-${KS_PASS:-android}}" --ks-key-alias "${KEY_ALIAS:-androiddebugkey}" \
    --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true \
    --out "$OUT/antigravity-zh.apk" "$OUT/app_aligned.apk"
fi
echo "[8/8] apksigner verify"
"$APKSIGNER" verify --verbose "$OUT/antigravity-zh.apk"
ls -lh "$OUT/antigravity-zh.apk"
