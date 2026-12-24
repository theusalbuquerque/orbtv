@echo off
setlocal
set "adb=%USERPROFILE%\Downloads\platform-tools\adb.exe"
if not exist "%adb%" set "adb=%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe"
set "tv=192.168.3.5:5555"
echo Autorize a depuracao na sua TCL se solicitado.
"%adb%" connect %tv%
"%adb%" -s %tv% get-state || goto erro
"%adb%" -s %tv% install -r "%~dp0OrbTV-1.2.0.apk" || goto erro
set "report=%~dp0Resultado-casinha.txt"
> "%report%" echo OrbTV 25 - destino HOME
"%adb%" -s %tv% shell cmd package resolve-activity --brief --user current -a android.intent.action.MAIN -c android.intent.category.HOME >> "%report%"
"%adb%" -s %tv% shell settings get secure enabled_accessibility_services | findstr /i /c:"com.vibe.tvlauncher.preview/" >nul
if errorlevel 1 (echo Servico Home do OrbTV nao confirmado >> "%report%") else (echo Servico Home do OrbTV ativado >> "%report%")
"%adb%" -s %tv% shell am start -n com.vibe.tvlauncher.preview/.MainActivity --ez vibe_remote_test true || goto erro
echo Aperte apenas a CASINHA na TV nos proximos 15 segundos. Nao aperte Voltar.
echo Aguarde a verificacao do sinal fisico.
"%adb%" -s %tv% shell -T sh -s < "%~dp0sinal-home.sh" >> "%report%" 2>&1
echo Se a TV oferecer associar uma tecla, confirme somente se foi a tecla desejada.
echo Se nao funcionar, apos 15 segundos voce pode testar o botao Menu.
echo Ao terminar, pressione uma tecla NO COMPUTADOR para salvar o relatorio.
pause
>> "%report%" echo Tela depois do teste
"%adb%" -s %tv% shell dumpsys activity activities | findstr /i "mResumedActivity topResumedActivity" >> "%report%"
"%adb%" -s %tv% shell logcat -d -t 1600 -s VibeTest:I VibeNav:I | findstr /i "VibeNav VibeTest" >> "%report%"
type "%report%"
echo Resultado salvo em Resultado-casinha.txt
pause
exit /b 0
:erro
echo Verifique a conexao ADB com a TV.
pause
exit /b 1
