@echo off
setlocal
set "adb=%USERPROFILE%\Downloads\platform-tools\adb.exe"
if not exist "%adb%" set "adb=%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe"
set "tv=192.168.3.5:5555"
echo YouTube no OrbTV - diagnostico
"%adb%" connect %tv%
"%adb%" -s %tv% shell pm list packages youtube
"%adb%" -s %tv% logcat -d -s VibeVideos:I
pause
