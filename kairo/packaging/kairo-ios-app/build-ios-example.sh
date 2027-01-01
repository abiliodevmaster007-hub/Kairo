#!/usr/bin/env bash
set -euo pipefail

# Builds KairoIos.xcframework (ios-arm64 + ios-arm64-simulator) and packages a real
# ad-hoc signed KairoEnterpriseDashboard.app bundle for the iOS 16+ Simulator (arm64)
# from examples/enterprise-dashboard — with zero third-party build tool dependencies.

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
KAIRO_ROOT="$(cd "${SCRIPT_DIR}/../.." && pwd)"
OUT_DIR="${1:-${KAIRO_ROOT}/build/ios}"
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

echo "[kairo-ios-app] Step 1/4: Building KairoIos.xcframework (ios-arm64 + ios-arm64-simulator)..."
bash "${XCFRAMEWORK_SCRIPT}" "${OUT_DIR}"

SIM_LIB="${OUT_DIR}/simulator/libkairo_ios_bridge.a"
if [[ ! -f "${SIM_LIB}" ]]; then
  echo "[kairo-ios-app] ERROR: Missing simulator static library at ${SIM_LIB}" >&2
  exit 1
fi

APP_BUNDLE="${OUT_DIR}/KairoEnterpriseDashboard.app"
rm -rf "${APP_BUNDLE}"
mkdir -p "${APP_BUNDLE}/kairo"

SIM_SDK="$(xcrun --sdk iphonesimulator --show-sdk-path)"

echo "[kairo-ios-app] Step 2/4: Compiling Swift UIKit/Metal host for iOS 16+ arm64 Simulator..."
xcrun --sdk iphonesimulator swiftc \
  -target arm64-apple-ios16.0-simulator \
  -sdk "${SIM_SDK}" \
  -module-name KairoEnterpriseDashboard \
  -import-objc-header "${BRIDGING_HEADER}" \
  -I "${BRIDGE_HEADERS}" \
  -O \
  "${SCRIPT_DIR}/AppDelegate.swift" \
  "${SCRIPT_DIR}/SceneDelegate.swift" \
  "${SCRIPT_DIR}/KairoViewController.swift" \
  "${SWIFT_HOST_VIEW}" \
  "${SIM_LIB}" \
  -lc++ \
  -framework UIKit \
  -framework QuartzCore \
  -framework Metal \
  -framework CoreText \
  -framework CoreGraphics \
  -framework Foundation \
  -o "${APP_BUNDLE}/KairoEnterpriseDashboard"

echo "[kairo-ios-app] Step 3/4: Embedding Info.plist & enterprise-dashboard resources..."
cp "${SCRIPT_DIR}/Info.plist" "${APP_BUNDLE}/Info.plist"
cp -R "${EXAMPLE_RES_DIR}/." "${APP_BUNDLE}/kairo/"

echo "[kairo-ios-app] Step 4/4: Ad-hoc signing simulator .app bundle..."
codesign --force --sign - --timestamp=none "${APP_BUNDLE}"

(
  cd "${OUT_DIR}"
  rm -f KairoEnterpriseDashboard-ios-simulator.app.zip KairoIos.xcframework.zip
  zip -qry KairoEnterpriseDashboard-ios-simulator.app.zip KairoEnterpriseDashboard.app
  (cd xcframework && zip -qry ../KairoIos.xcframework.zip KairoIos.xcframework)
)

echo "[kairo-ios-app] Built: ${OUT_DIR}/KairoEnterpriseDashboard-ios-simulator.app.zip"
echo "[kairo-ios-app] Built: ${OUT_DIR}/KairoIos.xcframework.zip"
