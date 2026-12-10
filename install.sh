#!/usr/bin/env sh
# Installs the latest Quiet Home on an Android TV over the network and makes it the home screen.
#
#   sh install.sh <tv-ip>
#   curl -fsSL https://raw.githubusercontent.com/VanskieW/quiet-tv-launcher/main/install.sh | sh -s -- <tv-ip>
#
# Needs: adb (Android platform-tools) and curl on this computer, and on the TV:
# Developer options > USB debugging (and Network debugging, if the TV has it) switched on.
set -e

TV="${1:?Usage: sh install.sh <tv-ip>}"
PKG="io.github.vanskiew.quiettv"
URL="https://github.com/VanskieW/quiet-tv-launcher/releases/latest/download/quiet-home.apk"
APK="${TMPDIR:-/tmp}/quiet-home.apk"

command -v adb >/dev/null 2>&1 || { echo "adb not found. Install Android platform-tools first."; exit 1; }

echo "Downloading the latest Quiet Home..."
curl -fL -o "$APK" "$URL"

echo "Connecting to $TV (accept 'Allow USB debugging?' on the TV if it asks)..."
adb connect "$TV:5555" >/dev/null
adb -s "$TV:5555" wait-for-device

echo "Installing..."
adb -s "$TV:5555" install -r "$APK"

echo "Making it the home screen..."
adb -s "$TV:5555" shell cmd package set-home-activity "$PKG/.MainActivity"

rm -f "$APK"
echo "Done. Press Home on the remote."
echo "To go back to the TV's own home screen later:"
echo "  adb -s $TV:5555 uninstall $PKG"
