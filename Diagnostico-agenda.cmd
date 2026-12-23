@echo off
setlocal
set "adb=%USERPROFILE%\Downloads\platform-tools\adb.exe"
if not exist "%adb%" set "adb=%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe"
set "tv=192.168.3.5:5555"
echo Diagnostico da agenda do OrbTV
"%adb%" connect %tv%
"%adb%" -s %tv% shell pm list packages calendar
"%adb%" -s %tv% shell dumpsys package com.vibe.tvlauncher.preview | findstr READ_CALENDAR
"%adb%" -s %tv% logcat -d -s VibeAgenda:I
pause
