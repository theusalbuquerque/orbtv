@echo off
setlocal EnableExtensions
set "adb=%USERPROFILE%\Downloads\platform-tools\adb.exe"
if not exist "%adb%" set "adb=%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe"
set "tv=192.168.3.5:5555"
if not exist "%adb%" goto erro
if not exist "%~dp0vibe-home.sh" goto erro
"%adb%" connect %tv%
"%adb%" -s %tv% get-state || goto erro
if /i "%~1"=="restore" goto restore
"%adb%" -s %tv% install -r "%~dp0OrbTV-1.2.1.apk" || goto erro
"%adb%" -s %tv% shell am start -W -n com.vibe.tvlauncher.preview/.MainActivity || goto erro
echo Confirme que o OrbTV abriu e funciona na TV.
echo S tenta definir o OrbTV como HOME no perfil 0. Se necessario, desativa
echo o launcher Google e, se houver conflito, o OrbTV antigo nesse perfil.
echo N mantem a instalacao sem alterar o launcher padrao.
echo Nao desligue a TV nem feche esta janela. Guarde Restaurar-padrao.cmd.
choice /C SN /N /M "OrbTV funcionando e deseja continuar? [S/N] "
if not "%errorlevel%"=="1" exit /b 1
"%adb%" -s %tv% shell -T "VIBE_ACTION=apply sh -s" < "%~dp0vibe-home.sh" > "%~dp0Resultado-padrao.txt" 2>&1
set "result=%errorlevel%"
type "%~dp0Resultado-padrao.txt"
if not "%result%"=="0" goto erro
findstr /b /c:"SUCESSO:" /c:"OrbTV ja e o padrao." "%~dp0Resultado-padrao.txt" >nul || goto erro
echo Teste a casinha. Antes de remover o OrbTV, execute Restaurar-padrao.cmd.
pause
exit /b 0
:restore
"%adb%" -s %tv% shell -T "VIBE_ACTION=restore sh -s" < "%~dp0vibe-home.sh"
if errorlevel 1 goto erro
pause
exit /b 0
:erro
echo Nao foi possivel confirmar. Confira a conexao e o arquivo Resultado-padrao.txt.
echo Para reativar o Google, execute Restaurar-padrao.cmd.
echo Emergencia: "%adb%" -s %tv% shell pm enable --user 0 com.google.android.tvlauncher
pause
exit /b 1
