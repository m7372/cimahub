#!/bin/sh
# CimaHub APK build script
# SDK layout expected under SDK dir:
#   platform/android-34/android.jar
#   bt/android-14/lib/d8.jar, bt/android-14/lib/apksigner.jar
set -e
SDK="${1:-/tmp/opencode/sdk}"
cd "$(dirname "$0")"
python3 tools/build_apk.py --sdk "$SDK"
cp -f out/cimahub.apk ../cimahub.apk
echo "==> /workspace/cimahub.apk"
