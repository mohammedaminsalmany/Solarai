#!/usr/bin/env bash
# Solar for macOS 6.0.0 — build a universal (arm64 + x86_64) Release Solar.app and package
# Solar-6.0.0.dmg (drag-to-Applications). Run on macOS with Xcode 26 installed.
#
#   ./build-dmg.sh
#
# Output: ./dist/Solar-6.0.0.dmg  (+ SHA-256 printed at the end)
set -euo pipefail

APP_NAME="Solar"
VERSION="6.0.0"
BUNDLE_ID="com.ranfeld.solar.mac"
MIN_MACOS="15.0"

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
DERIVED="$ROOT/.build/DerivedData"
DIST="$ROOT/dist"
APP="$DERIVED/Build/Products/Release/$APP_NAME.app"
STAGE="$ROOT/.build/dmg-stage"
DMG="$DIST/$APP_NAME-$VERSION.dmg"

echo "==> Solar for macOS $VERSION — universal Release build"

if ! command -v xcodebuild >/dev/null 2>&1; then
  echo "error: xcodebuild not found. Install Xcode 26 on macOS 26 (Tahoe) to build Solar." >&2
  exit 1
fi

echo "==> Xcode: $(xcodebuild -version | tr '\n' ' ')"

echo "==> Building $APP_NAME (arm64 + x86_64, Release)…"
xcodebuild \
  -project "$ROOT/SolarMac.xcodeproj" \
  -scheme "$APP_NAME" \
  -configuration Release \
  -derivedDataPath "$DERIVED" \
  ARCHS="arm64 x86_64" \
  ONLY_ACTIVE_ARCH=NO \
  MACOSX_DEPLOYMENT_TARGET="$MIN_MACOS" \
  CODE_SIGN_IDENTITY="-" \
  CODE_SIGNING_REQUIRED=NO \
  CODE_SIGNING_ALLOWED=NO \
  build

if [[ ! -d "$APP" ]]; then
  echo "error: $APP was not produced." >&2
  exit 1
fi

echo "==> Verifying architectures…"
if command -v lipo >/dev/null 2>&1; then
  lipo -info "$APP/Contents/MacOS/$APP_NAME" || true
fi

echo "==> Ad-hoc signing $APP…"
codesign --force --deep --sign - "$APP"
codesign --verify --deep --strict "$APP"

echo "==> Staging drag-to-Applications DMG…"
rm -rf "$STAGE" "$DMG"
mkdir -p "$STAGE" "$DIST"
cp -R "$APP" "$STAGE/$APP_NAME.app"
ln -s /Applications "$STAGE/Applications"

echo "==> Creating $DMG…"
hdiutil create \
  -volname "$APP_NAME $VERSION" \
  -srcfolder "$STAGE" \
  -ov -format UDZO \
  "$DMG"

echo "==> Done"
echo "App:  $APP"
echo "DMG:  $DMG"
if command -v shasum >/dev/null 2>&1; then
  shasum -a 256 "$DMG"
fi
