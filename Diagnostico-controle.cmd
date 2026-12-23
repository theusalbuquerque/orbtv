@echo off
setlocal
set "adb=%USERPROFILE%\Downloads\platform-tools\adb.exe"
if not exist "%adb%" set "adb=%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe"
set "tv=192.168.3.5:5555"
echo Autorize a depuracao na sua TCL se solicitado.
"%adb%" connect %tv%
"%adb%" -s %tv% get-state || goto erro
echo Modelo e versao Android:
"%adb%" -s %tv% shell getprop ro.product.model
"%adb%" -s %tv% shell getprop ro.build.version.release
echo HOME padrao:
"%adb%" -s %tv% shell cmd package resolve-activity --brief --user current -a android.intent.action.MAIN -c android.intent.category.HOME
echo Abra Filmes no OrbTV e aperte HOME no controle. Depois pressione uma tecla no PC.
pause
echo Aplicativo em primeiro plano depois do HOME fisico:
call :focus
echo Agora abra Series no OrbTV. Ao pressionar uma tecla no PC, o ADB vai enviar HOME.
pause
"%adb%" -s %tv% shell input keyevent KEYCODE_HOME
timeout /t 2 /nobreak >nul
echo Aplicativo em primeiro plano depois do HOME enviado pelo ADB:
call :focus
echo Eventos de navegacao do OrbTV:
"%adb%" -s %tv% logcat -d -t 4000 -s VibeNav:I | findstr /i "VibeNav"
pause
exit /b 0
:focus
"%adb%" -s %tv% shell dumpsys activity activities | findstr /i "mResumedActivity topResumedActivity"
exit /b 0
:erro
echo Confira a conexao com a TV.
pause
exit /b 1
