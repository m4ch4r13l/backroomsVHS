@echo off
setlocal enabledelayedexpansion

set VERSION_NAME=
for /f "tokens=2 delims==" %%A in ('findstr /R "versionName.*=" app\build.gradle.kts') do (
  set "RAW=%%A"
  set "RAW=!RAW: =!"
  set "RAW=!RAW:"=!"
  set "VERSION_NAME=!RAW!"
)

if "%VERSION_NAME%"=="" (
  echo Error: no se pudo leer versionName de app\build.gradle.kts
  exit /b 1
)

set "OUT_APK=.\BackroomsVHS-v%VERSION_NAME%.apk"
echo Compilando Backrooms VHS v%VERSION_NAME% (debug APK)...
call gradlew.bat assembleDebug
if errorlevel 1 (
  echo Error durante la compilacion.
  exit /b 1
)

set "APK_SRC=app\build\outputs\apk\debug\app-debug.apk"
if exist "%APK_SRC%" (
  del /Q .\*.apk >nul 2>&1
  copy /Y "%APK_SRC%" "%OUT_APK%" >nul
  echo Listo: %OUT_APK% generado correctamente.
) else (
  echo Error: no se encontro %APK_SRC%
  exit /b 1
)
