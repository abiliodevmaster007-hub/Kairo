#!/usr/bin/env bash
set -euo pipefail

# Builds KairoIos.xcframework (ios-arm64 + ios-arm64-simulator),
# a simulator app bundle (KairoEnterpriseDashboard-ios-simulator.app.zip),
# and a physical-device unsigned IPA installer (KairoEnterpriseDashboard-ios-unsigned.ipa)
# from examples/enterprise-dashboard — with zero third-party build tool dependencies.

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
KAIRO_ROOT="$(cd "${SCRIPT_DIR}/../.." && pwd)"
RAW_OUT_DIR="${1:-${KAIRO_ROOT}/build/ios}"
mkdir -p "${RAW_OUT_DIR}"
OUT_DIR="$(cd "${RAW_OUT_DIR}" && pwd)"
EXAMPLE_RES_DIR="${KAIRO_ROOT}/examples/enterprise-dashboard/src/main/res/kairo"
SWIFT_HOST_VIEW="${KAIRO_ROOT}/libraries/kairo-renderer-ios/src/main/native/swift/KairoMetalHostView.swift"
BRIDGE_HEADERS="${KAIRO_ROOT}/libraries/kairo-renderer-ios/src/main/native/include"
BRIDGING_HEADER="${SCRIPT_DIR}/KairoEnterpriseDashboard-Bridging-Header.h"
XCFRAMEWORK_SCRIPT="${KAIRO_ROOT}/libraries/kairo-platform-ios/src/main/native/scripts/build_xcframework.sh"

if [[ "$(uname -s)" != "Darwin" ]]; then
  echo "[kairo-ios-app] ERROR: Building iOS app requires macOS with Xcode (iOS 16+ SDK)." >&2
  exit 1
fi

command -v xcrun >/dev/null 2>&1 || {
  echo "[kairo-ios-app] ERROR: xcrun not found on PATH." >&2
  exit 1
}

echo "[kairo-ios-app] Step 1/5: Building KairoIos.xcframework (ios-arm64 + ios-arm64-simulator)..."
bash "${XCFRAMEWORK_SCRIPT}" "${OUT_DIR}"

build_app_bundle() {
  local sdk="$1"
  local target_triple="$2"
  local static_lib="$3"
  local app_bundle="$4"
  local sdk_path

  if [[ ! -f "${static_lib}" ]]; then
    echo "[kairo-ios-app] ERROR: Missing static library at ${static_lib}" >&2
    exit 1
  fi

  rm -rf "${app_bundle}"
  mkdir -p "${app_bundle}/kairo"
  sdk_path="$(xcrun --sdk "${sdk}" --show-sdk-path)"

  echo "[kairo-ios-app] Compiling Swift UIKit/Metal host (${sdk} / ${target_triple})..."
  xcrun --sdk "${sdk}" swiftc \
    -target "${target_triple}" \
    -sdk "${sdk_path}" \
    -module-name KairoEnterpriseDashboard \
    -import-objc-header "${BRIDGING_HEADER}" \
    -I "${BRIDGE_HEADERS}" \
    -O \
    "${SCRIPT_DIR}/AppDelegate.swift" \
    "${SCRIPT_DIR}/SceneDelegate.swift" \
    "${SCRIPT_DIR}/KairoViewController.swift" \
    "${SWIFT_HOST_VIEW}" \
    "${static_lib}" \
    -lc++ \
    -framework UIKit \
    -framework QuartzCore \
    -framework Metal \
    -framework CoreText \
    -framework CoreGraphics \
    -framework Foundation \
    -o "${app_bundle}/KairoEnterpriseDashboard"

  cp "${SCRIPT_DIR}/Info.plist" "${app_bundle}/Info.plist"
  cp -R "${EXAMPLE_RES_DIR}/." "${app_bundle}/kairo/"
  codesign --force --sign - --timestamp=none "${app_bundle}"
}

echo "[kairo-ios-app] Step 2/5: Building arm64 Simulator .app bundle..."
build_app_bundle \
  "iphonesimulator" \
  "arm64-apple-ios16.0-simulator" \
  "${OUT_DIR}/simulator/libkairo_ios_bridge.a" \
  "${OUT_DIR}/KairoEnterpriseDashboard.app"

echo "[kairo-ios-app] Step 3/5: Building arm64 physical-device .app bundle..."
IPA_STAGE="${OUT_DIR}/ipa-stage"
rm -rf "${IPA_STAGE}"
mkdir -p "${IPA_STAGE}/Payload"
build_app_bundle \
  "iphoneos" \
  "arm64-apple-ios16.0" \
  "${OUT_DIR}/device/libkairo_ios_bridge.a" \
  "${IPA_STAGE}/Payload/KairoEnterpriseDashboard.app"

echo "[kairo-ios-app] Step 4/5: Packaging unsigned IPA installer (KairoEnterpriseDashboard-ios-unsigned.ipa)..."
(
  cd "${IPA_STAGE}"
  rm -f "${OUT_DIR}/KairoEnterpriseDashboard-ios-unsigned.ipa"
  zip -qry "${OUT_DIR}/KairoEnterpriseDashboard-ios-unsigned.ipa" Payload
)

echo "[kairo-ios-app] Step 5/5: Archiving Simulator .app and XCFramework..."
(
  cd "${OUT_DIR}"
  rm -f KairoEnterpriseDashboard-ios-simulator.app.zip KairoIos.xcframework.zip
  zip -qry KairoEnterpriseDashboard-ios-simulator.app.zip KairoEnterpriseDashboard.app
  (cd xcframework && zip -qry ../KairoIos.xcframework.zip KairoIos.xcframework)
)

echo "[kairo-ios-app] Built IPA:         ${OUT_DIR}/KairoEnterpriseDashboard-ios-unsigned.ipa"
echo "[kairo-ios-app] Built Simulator:   ${OUT_DIR}/KairoEnterpriseDashboard-ios-simulator.app.zip"
echo "[kairo-ios-app] Built XCFramework: ${OUT_DIR}/KairoIos.xcframework.zip"
