#!/usr/bin/env bash
set -euo pipefail

# Packages Kairo iOS 16+ static libraries (GraalVM Native Image via Gluon Substrate
# + Metal/Skia C++ engine) into a single Apple XCFramework bundle.
#
# Requirements (macOS host):
#   - Xcode 14+ with iOS 16+ SDK
#   - GraalVM 22+ (Java 17) & Gluon Substrate toolchain
#   - Optional: prebuilt Skia static library (set SKIA_IOS_DIR to enable -DKAIRO_WITH_SKIA)

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/../../../../../.." && pwd)"
OUT_DIR="${1:-${REPO_ROOT}/build/ios}"
HEADERS_DIR="${REPO_ROOT}/libraries/kairo-renderer-ios/src/main/native/include"
NATIVE_SRC="${REPO_ROOT}/libraries/kairo-renderer-ios/src/main/native/src/kairo_metal_skia_engine.mm"

if [[ "$(uname -s)" != "Darwin" ]]; then
  echo "[kairo-ios] ERROR: XCFramework packaging requires macOS with Xcode (iOS 16+ SDK)." >&2
  exit 1
fi

command -v xcodebuild >/dev/null 2>&1 || {
  echo "[kairo-ios] ERROR: xcodebuild not found on PATH." >&2
  exit 1
}

mkdir -p "${OUT_DIR}/device" "${OUT_DIR}/simulator" "${OUT_DIR}/xcframework"

SKIA_FLAGS=()
if [[ -n "${SKIA_IOS_DIR:-}" && -d "${SKIA_IOS_DIR}" ]]; then
  SKIA_FLAGS+=("-DKAIRO_WITH_SKIA" "-I${SKIA_IOS_DIR}")
  echo "[kairo-ios] Skia Metal static headers enabled from ${SKIA_IOS_DIR}"
else
  echo "[kairo-ios] SKIA_IOS_DIR not set; compiling Metal surface bridge without Skia rasterizer."
fi

compile_slice() {
  local sdk="$1"
  local arch="$2"
  local min_ver_flag="$3"
  local slice_dir="$4"
  local sdk_path
  sdk_path="$(xcrun --sdk "${sdk}" --show-sdk-path)"

  echo "[kairo-ios] Compiling kairo_metal_skia_engine.mm (${sdk} / ${arch})..."
  xcrun --sdk "${sdk}" clang++ \
    -std=c++17 \
    -fobjc-arc \
    -arch "${arch}" \
    "${min_ver_flag}" \
    -isysroot "${sdk_path}" \
    -I"${HEADERS_DIR}" \
    ${SKIA_FLAGS[@]+"${SKIA_FLAGS[@]}"} \
    -c "${NATIVE_SRC}" \
    -o "${slice_dir}/kairo_metal_skia_engine.o"

  xcrun ar rcs "${slice_dir}/libkairo_ios_bridge.a" "${slice_dir}/kairo_metal_skia_engine.o"
}

compile_slice "iphoneos" "arm64" "-mios-version-min=16.0" "${OUT_DIR}/device"
compile_slice "iphonesimulator" "arm64" "-mios-simulator-version-min=16.0" "${OUT_DIR}/simulator"

XCFRAMEWORK_PATH="${OUT_DIR}/xcframework/KairoIos.xcframework"
rm -rf "${XCFRAMEWORK_PATH}"

xcodebuild -create-xcframework \
  -library "${OUT_DIR}/device/libkairo_ios_bridge.a" \
  -headers "${HEADERS_DIR}" \
  -library "${OUT_DIR}/simulator/libkairo_ios_bridge.a" \
  -headers "${HEADERS_DIR}" \
  -output "${XCFRAMEWORK_PATH}"

echo "[kairo-ios] Built XCFramework: ${XCFRAMEWORK_PATH}"
echo "[kairo-ios] Next: link Gluon Substrate GraalVM static slice alongside KairoIos.xcframework in Xcode."
