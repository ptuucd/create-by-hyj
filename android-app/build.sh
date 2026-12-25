#!/usr/bin/env bash
set -euo pipefail

PROJECT_DIR="$(cd "$(dirname "$0")" && pwd)"
SDK_DIR="/opt/android-sdk"
BUILD_TOOLS="${SDK_DIR}/build-tools/35.0.0"
ANDROID_JAR="${SDK_DIR}/platforms/android-35/android.jar"

VERSION_CODE="22"
VERSION_NAME="1.6.0"

BUILD_DIR="${PROJECT_DIR}/build"
GEN_DIR="${BUILD_DIR}/gen"
OBJ_DIR="${BUILD_DIR}/obj"
DEX_DIR="${BUILD_DIR}/dex"
KEYSTORE="${PROJECT_DIR}/hyj-release.jks"
APK_UNALIGNED="${BUILD_DIR}/hyj-quiz-unaligned.apk"
APK_ALIGNED="${BUILD_DIR}/hyj-quiz-aligned.apk"
APK_FINAL="${BUILD_DIR}/HYJ-Quiz-v${VERSION_NAME}.apk"

rm -rf "${BUILD_DIR}"
mkdir -p "${GEN_DIR}" "${OBJ_DIR}" "${DEX_DIR}"

echo "[1/6] Compiling resources with aapt2..."
"${BUILD_TOOLS}/aapt2" compile --dir "${PROJECT_DIR}/res" -o "${BUILD_DIR}/res.zip"

echo "[2/6] Linking resources and generating R.java..."
"${BUILD_TOOLS}/aapt2" link \
  -o "${APK_UNALIGNED}" \
  -I "${ANDROID_JAR}" \
  --manifest "${PROJECT_DIR}/AndroidManifest.xml" \
  --java "${GEN_DIR}" \
  --min-sdk-version 24 \
  --target-sdk-version 35 \
  --version-code "${VERSION_CODE}" \
  --version-name "${VERSION_NAME}" \
  "${BUILD_DIR}/res.zip"

echo "[3/6] Compiling Java sources..."
mapfile -t JAVA_FILES < <(find "${PROJECT_DIR}/src" "${GEN_DIR}" -name '*.java')
javac \
  -source 11 -target 11 \
  -encoding UTF-8 \
  -classpath "${ANDROID_JAR}" \
  -d "${OBJ_DIR}" \
  "${JAVA_FILES[@]}"

echo "[4/6] Dexing bytecode with d8..."
mapfile -t CLASS_FILES < <(find "${OBJ_DIR}" -name '*.class')
"${BUILD_TOOLS}/d8" \
  --release \
  --min-api 24 \
  --lib "${ANDROID_JAR}" \
  --output "${DEX_DIR}" \
  "${CLASS_FILES[@]}"

echo "[5/6] Adding uncompressed classes.dex and aligning APK..."
(cd "${DEX_DIR}" && zip -0 -q -u "${APK_UNALIGNED}" classes.dex)
"${BUILD_TOOLS}/zipalign" -p -f 4 "${APK_UNALIGNED}" "${APK_ALIGNED}"

echo "[6/6] Signing APK with apksigner..."
if [ ! -f "${KEYSTORE}" ]; then
  keytool -genkeypair -noprompt \
    -keystore "${KEYSTORE}" \
    -storepass hyjquiz2026 \
    -keypass hyjquiz2026 \
    -alias hyjquiz \
    -keyalg RSA \
    -keysize 2048 \
    -validity 10000 \
    -dname "CN=HYJ Quiz, OU=HYJ, O=HYJ, L=Taipei, ST=Taiwan, C=TW"
fi

"${BUILD_TOOLS}/apksigner" sign \
  --ks "${KEYSTORE}" \
  --ks-key-alias hyjquiz \
  --ks-pass pass:hyjquiz2026 \
  --key-pass pass:hyjquiz2026 \
  --min-sdk-version 24 \
  --v1-signing-enabled true \
  --v2-signing-enabled true \
  --v3-signing-enabled true \
  --out "${APK_FINAL}" \
  "${APK_ALIGNED}"

echo "Build complete: ${APK_FINAL}"
ls -lh "${APK_FINAL}"
