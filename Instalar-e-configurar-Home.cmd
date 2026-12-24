@echo off
setlocal
set "adb=%USERPROFILE%\Downloads\platform-tools\adb.exe"
if not exist "%adb%" set "adb=%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe"
set "tv=192.168.3.5:5555"
echo Autorize a depuracao na sua TCL se solicitado.
"%adb%" connect %tv%
"%adb%" -s %tv% get-state || goto erro
"%adb%" -s %tv% install -r "%~dp0OrbTV-1.2.1.apk" || goto erro
echo Na TV, ative OrbTV - Botao Home em Acessibilidade e confirme.
echo Volte ao CMD e pressione uma tecla para abrir o OrbTV.
"%adb%" -s %tv% shell am start -a android.settings.ACCESSIBILITY_SETTINGS
pause
"%adb%" -s %tv% shell settings get secure enabled_accessibility_services | findstr /i /c:"com.vibe.tvlauncher.preview/" >nul
if errorlevel 1 echo Ativacao nao confirmada. Verifique Acessibilidade na TV.
"%adb%" -s %tv% shell am start -n com.vibe.tvlauncher.preview/.MainActivity || goto erro
echo Abra Filmes, escolha um titulo e pressione HOME no controle. Depois pressione uma tecla no PC.
pause
"%adb%" -s %tv% shell dumpsys activity activities | findstr /i "mResumedActivity topResumedActivity"
"%adb%" -s %tv% logcat -d -t 1200 -s VibeNav:I | findstr /i "remote-home reset home-intent system-home connected"
pause
exit /b 0
:erro
echo Confira a conexao com a TV e a instalacao.
pause
exit /b 1
