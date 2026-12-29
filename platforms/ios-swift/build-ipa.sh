#!/usr/bin/env bash
# Solar for iOS 1.0.0 — one-command build script.
#
#   ./build-ipa.sh simulator        Build for the iOS Simulator and launch on a booted iPhone
#   ./build-ipa.sh adhoc            Build an UNSIGNED Solar-iOS-1.0.0-unsigned.ipa (Sideloadly / AltStore)
#   ./build-ipa.sh archive          Signed archive + App Store Connect .ipa (needs DEVELOPMENT_TEAM)
#   ./build-ipa.sh test             Run SolarCoreTests with SwiftPM (swift test)
#   ./build-ipa.sh clean            Remove build/ and build-sim/
#
# Optional environment overrides:
#   DEVELOPMENT_TEAM=ABCDE12345     Apple Team ID (archive mode)
#   EXPORT_METHOD=app-store-connect | release-testing | debugging   (archive mode, default app-store-connect)
#   SIM_DEVICE="iPhone 16"          Simulator device name (simulator mode)
set -euo pipefail

cd "$(dirname "$0")"

PROJECT="SolarIOS.xcodeproj"
SCHEME="Solar"
VERSION="1.0.0"
MODE="${1:-adhoc}"
SIM_DEVICE="${SIM_DEVICE:-iPhone 16}"

need_xcode() {
  if ! command -v xcodebuild >/dev/null 2>&1; then
    echo "error: xcodebuild not found — run this script on macOS with Xcode 16 or Xcode 26 (iOS 17+ SDK)." >&2
    exit 1
  fi
  echo "Xcode: $(xcodebuild -version | tr '\n' ' ')"
}

case "$MODE" in
  test)
    echo "==> swift test (SolarCoreTests)"
    swift test
    ;;

  clean)
    rm -rf build build-sim dist
    echo "Cleaned build/, build-sim/, dist/"
    ;;

  simulator)
    need_xcode
    echo "==> Building $SCHEME for iOS Simulator (Debug)"
    xcodebuild -project "$PROJECT" -scheme "$SCHEME" -configuration Debug \
      -sdk iphonesimulator -derivedDataPath build-sim \
      CODE_SIGNING_ALLOWED=NO build
    APP="build-sim/Build/Products/Debug-iphonesimulator/Solar.app"
    echo "==> Built: $APP"
    if xcrun simctl list devices booted | grep -q "Booted"; then
      echo "==> Installing on the booted simulator"
      xcrun simctl install booted "$APP"
      xcrun simctl launch booted app.solar.ios || true
    else
      echo "No booted simulator. Start one with:  xcrun simctl boot '$SIM_DEVICE' && open -a Simulator"
    fi
    ;;

  adhoc)
    need_xcode
    echo "==> Building $SCHEME for device (Release, unsigned)"
    xcodebuild -project "$PROJECT" -scheme "$SCHEME" -configuration Release \
      -sdk iphoneos -derivedDataPath build \
      CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO CODE_SIGN_STYLE=Manual \
      CODE_SIGN_IDENTITY="" DEVELOPMENT_TEAM="" build
    APP="build/Build/Products/Release-iphoneos/Solar.app"
    rm -rf dist
    mkdir -p dist/Payload
    cp -R "$APP" dist/Payload/
    (cd dist && zip -qry "../Solar-iOS-${VERSION}-unsigned.ipa" Payload)
    echo "==> Wrote Solar-iOS-${VERSION}-unsigned.ipa"
    ls -lh "Solar-iOS-${VERSION}-unsigned.ipa"
    shasum -a 256 "Solar-iOS-${VERSION}-unsigned.ipa"
    ;;

  archive)
    need_xcode
    if [[ -z "${DEVELOPMENT_TEAM:-}" ]]; then
      echo "error: archive mode needs DEVELOPMENT_TEAM=ABCDE12345 (your Apple Team ID)." >&2
      exit 1
    fi
    EXPORT_METHOD="${EXPORT_METHOD:-app-store-connect}"
    echo "==> Archiving $SCHEME (Release) for Team $DEVELOPMENT_TEAM"
    xcodebuild -project "$PROJECT" -scheme "$SCHEME" -configuration Release \
      -destination 'generic/platform=iOS' -archivePath "build/Solar-${VERSION}.xcarchive" \
      DEVELOPMENT_TEAM="$DEVELOPMENT_TEAM" CODE_SIGN_STYLE=Automatic archive
    cat > build/ExportOptions.plist <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
  <key>method</key><string>${EXPORT_METHOD}</string>
  <key>teamID</key><string>${DEVELOPMENT_TEAM}</string>
  <key>signingStyle</key><string>automatic</string>
  <key>stripSwiftSymbols</key><true/>
  <key>compileBitcode</key><false/>
</dict>
</plist>
PLIST
    xcodebuild -exportArchive -archivePath "build/Solar-${VERSION}.xcarchive" \
      -exportPath "build/export" -exportOptionsPlist build/ExportOptions.plist
    echo "==> Exported: build/export/  (upload to TestFlight / App Store Connect from Xcode Organizer)"
    ;;

  *)
    echo "usage: $0 [simulator|adhoc|archive|test|clean]"
    exit 2
    ;;
esac
