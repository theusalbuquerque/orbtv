@echo off
setlocal
set "adb=%USERPROFILE%\Downloads\platform-tools\adb.exe"
if not exist "%adb%" set "adb=%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe"
set "tv=192.168.3.5:5555"
if not "%~1"=="" set "tv=%~1"
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0build.ps1" || goto errobuild
echo Autorize a depuracao na sua TCL se solicitado.
"%adb%" connect %tv%
"%adb%" -s %tv% get-state || goto erro
"%adb%" -s %tv% install -r "%~dp0OrbTV-1.2.0.apk" || goto erro
"%adb%" -s %tv% shell am start -S -W -n com.vibe.tvlauncher.preview/.MainActivity || goto erro
"%adb%" -s %tv% shell dumpsys package com.vibe.tvlauncher.preview | findstr /i "versionName"
echo Diagnostico da pagina inicial:
"%adb%" -s %tv% logcat -d -t 250 -s VibeCatalog:I
echo Modelo da TV:
"%adb%" -s %tv% shell getprop ro.product.model
echo Versao do Android:
"%adb%" -s %tv% shell getprop ro.build.version.release
echo Tela inicial que o Android abre com HOME:
"%adb%" -s %tv% shell cmd package resolve-activity --brief --user current -a android.intent.action.MAIN -c android.intent.category.HOME
echo Se nao aparecer com.vibe.tvlauncher.preview, execute Definir-padrao.cmd para usar o OrbTV.
echo OrbTV Beta aberto. O launcher padrao nao foi alterado.
pause
exit /b 0
:erro
echo Confira o IP, a rede e a autorizacao na TV e tente outra vez.
pause
exit /b 1


:errobuild
echo Falha na compilacao. Nenhum APK foi instalado.
pause
exit /b 1
