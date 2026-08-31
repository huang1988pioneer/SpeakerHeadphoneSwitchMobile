#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
IOS_DIR="$ROOT_DIR/ios"
VERSION="${MARKETING_VERSION:-1.0.0}"
CONFIGURATION="${CONFIGURATION:-Release}"
OUTPUT_PATH="${1:-$ROOT_DIR/dist/SpeakerHeadphoneSwitchMobile-v${VERSION}-ios-unsigned.ipa}"
DERIVED_DATA_PATH="${DERIVED_DATA_PATH:-$IOS_DIR/build/DerivedData}"

# Resolve optional relative paths before changing into the iOS directory.
if [[ "$OUTPUT_PATH" != /* ]]; then OUTPUT_PATH="$ROOT_DIR/$OUTPUT_PATH"; fi
if [[ "$DERIVED_DATA_PATH" != /* ]]; then DERIVED_DATA_PATH="$ROOT_DIR/$DERIVED_DATA_PATH"; fi

if ! command -v xcodebuild >/dev/null 2>&1; then
    echo "xcodebuild is required to create the iOS app." >&2
    exit 1
fi
if ! command -v xcodegen >/dev/null 2>&1; then
    echo "xcodegen is required. Install it with: brew install xcodegen" >&2
    exit 1
fi

mkdir -p "$(dirname "$OUTPUT_PATH")"
cd "$IOS_DIR"

PROJECT="$IOS_DIR/SpeakerHeadphoneSwitchMobile.xcodeproj"
if [[ ! -d "$PROJECT" || "${REGENERATE_PROJECT:-0}" == "1" ]]; then
    xcodegen generate --spec project.yml
fi

echo "Building unsigned iOS app (${CONFIGURATION}, generic iOS device)…"
xcodebuild \
    -project "$PROJECT" \
    -scheme SpeakerHeadphoneSwitchMobile \
    -configuration "$CONFIGURATION" \
    -sdk iphoneos \
    -destination 'generic/platform=iOS' \
    -derivedDataPath "$DERIVED_DATA_PATH" \
    CODE_SIGNING_ALLOWED=NO \
    CODE_SIGNING_REQUIRED=NO \
    CODE_SIGN_IDENTITY="" \
    MARKETING_VERSION="$VERSION" \
    build

APP_PATH="$DERIVED_DATA_PATH/Build/Products/${CONFIGURATION}-iphoneos/SpeakerHeadphoneSwitchMobile.app"
if [[ ! -d "$APP_PATH" ]]; then
    echo "Build completed without an app at: $APP_PATH" >&2
    exit 1
fi

STAGING_DIR="$(mktemp -d "${TMPDIR:-/tmp}/speakerheadphoneswitchmobile-ios.XXXXXX")"
cleanup() {
    rm -rf "$STAGING_DIR"
}
trap cleanup EXIT

mkdir -p "$STAGING_DIR/Payload"
COPYFILE_DISABLE=1 ditto --norsrc "$APP_PATH" "$STAGING_DIR/Payload/SpeakerHeadphoneSwitchMobile.app"
rm -f "$OUTPUT_PATH"
(cd "$STAGING_DIR" && COPYFILE_DISABLE=1 zip -qry "$OUTPUT_PATH" Payload)

unzip -tq "$OUTPUT_PATH" >/dev/null
if zipinfo -1 "$OUTPUT_PATH" | grep -qE '(^|/)\._|__MACOSX'; then
    echo "IPA contains AppleDouble metadata; refusing to publish it." >&2
    exit 1
fi

echo "Created: $OUTPUT_PATH"
shasum -a 256 "$OUTPUT_PATH"
echo "Note: this IPA is unsigned and is not a normal install/TestFlight artifact."
