#!/bin/bash
# Recompresses the jpackage .deb from zstd to xz, which older dpkg versions can read.
set -euo pipefail

# Paths are resolved from this script's location, so it runs from any directory
SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
BUILD_DIR="$SCRIPT_DIR/build"
JPACKAGE_DIR="$BUILD_DIR/jpackage"
TEMP_DIR="$BUILD_DIR/repackage"

# Exactly one .deb is expected: picking one of several could repackage a stale build
shopt -s nullglob
DEB_FILES=("$JPACKAGE_DIR"/*.deb)
shopt -u nullglob
if [ "${#DEB_FILES[@]}" -eq 0 ]; then
  echo "Error: no .deb file found in $JPACKAGE_DIR" >&2
  exit 1
fi
if [ "${#DEB_FILES[@]}" -gt 1 ]; then
  echo "Error: more than one .deb file in $JPACKAGE_DIR, remove the stale ones:" >&2
  printf '  %s\n' "${DEB_FILES[@]}" >&2
  exit 1
fi

DEB_FILE="${DEB_FILES[0]}"
DEB_FILENAME="$(basename "$DEB_FILE")"
NEW_DEB="$DEB_FILE.tmp"
echo "Found .deb file: $DEB_FILENAME"

cleanup() {
  rm -rf "$TEMP_DIR"
  rm -f "$NEW_DEB"
}
trap cleanup EXIT

rm -rf "$TEMP_DIR"
mkdir -p "$TEMP_DIR"
cd "$TEMP_DIR"

ar x "$DEB_FILE"
# dpkg on Debian already compresses with xz; only a zstd package (as built on Ubuntu) needs converting
if [ ! -f control.tar.zst ] || [ ! -f data.tar.zst ]; then
  echo "Already not zstd ($(ls control.tar.* data.tar.* | tr '\n' ' ')), leaving $DEB_FILENAME as it is"
  exit 0
fi
unzstd -q control.tar.zst
unzstd -q data.tar.zst
xz -c control.tar > control.tar.xz
xz -c data.tar > data.tar.xz

# Built beside the original and checked before it replaces it, so a failure leaves the original in place
ar cr "$NEW_DEB" debian-binary control.tar.xz data.tar.xz
dpkg-deb --info "$NEW_DEB" > /dev/null
dpkg-deb --contents "$NEW_DEB" > /dev/null
mv "$NEW_DEB" "$DEB_FILE"

echo "Repackaging complete: $DEB_FILENAME"
