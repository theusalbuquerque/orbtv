@echo off
setlocal
set "adb=%USERPROFILE%\Downloads\platform-tools\adb.exe"
if not exist "%adb%" set "adb=%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe"
set "tv=192.168.3.5:5555"
if not "%~1"=="" set "tv=%~1"
"%adb%" connect %tv%
"%adb%" -s %tv% get-state || goto erro
echo === Versao do OrbTV ===
"%adb%" -s %tv% shell dumpsys package com.vibe.tvlauncher.preview | findstr /i "versionName"
echo === Deteccao e indexacao do catalogo ===
"%adb%" -s %tv% logcat -d -s VibeCatalog:I
pause
exit /b 0
:erro
echo Confira o IP, a rede e a autorizacao da TV.
pause
exit /b 1
