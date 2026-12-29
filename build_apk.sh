#!/usr/bin/env bash
set -euo pipefail

VERSION_NAME="$(sed -n 's/.*versionName[[:space:]]*=[[:space:]]*"\([^"]*\)".*/\1/p' app/build.gradle.kts | head -n 1)"
if [ -z "$VERSION_NAME" ]; then
  echo "Error: no se pudo leer versionName de app/build.gradle.kts"
  exit 1
fi

OUT_APK="./BackroomsVHS-v${VERSION_NAME}.apk"
echo "Compilando Backrooms VHS v${VERSION_NAME} (debug APK)..."
chmod +x ./gradlew || true
./gradlew assembleDebug

APK_SRC="app/build/outputs/apk/debug/app-debug.apk"
if [ -f "$APK_SRC" ]; then
  rm -f ./*.apk
  cp -f "$APK_SRC" "$OUT_APK"
  echo "Listo: $OUT_APK generado correctamente."
else
  echo "Error: no se encontró $APK_SRC"
  exit 1
fi
