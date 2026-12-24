$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
$sdk="$HOME\AppData\Local\Android\Sdk"
$bt="$sdk\build-tools\35.0.0"
$api="$sdk\platforms\android-35\android.jar"
function CheckBuild { if ($LASTEXITCODE -ne 0) {throw "Build failed $LASTEXITCODE"} }
if (Test-Path build) { Remove-Item build -Recurse -Force }
New-Item -ItemType Directory -Force build,build/classes | Out-Null
javac -encoding UTF-8 -source 8 -target 8 -classpath $api -d build/classes MainActivity.java HomeEntry.java VideoFeed.java VibeUpdater.java OrbClock.java OrbClockState.java
CheckBuild
jar cf build/app.jar -C build/classes .
CheckBuild
& "$bt\d8.bat" --min-api 21 --lib $api --output build build/app.jar
CheckBuild
& "$bt\aapt2.exe" compile --dir res -o build/resources.zip
CheckBuild
Copy-Item assets build/assets -Recurse
if ($env:VIBE_TMDB_TOKEN) { [IO.File]::WriteAllText("$PSScriptRoot/build/assets/tmdb-token.txt", $env:VIBE_TMDB_TOKEN.Trim()) }
& "$bt\aapt2.exe" link -A build/assets -I $api --manifest AndroidManifest.xml -o build/base.apk build/resources.zip
CheckBuild
Push-Location build
& "$bt\aapt.exe" add base.apk classes.dex
Pop-Location
CheckBuild
& "$bt\zipalign.exe" -f 4 build/base.apk build/aligned.apk
CheckBuild
& "$bt\apksigner.bat" sign --ks "$HOME\.android\debug.keystore" --ks-pass pass:android --ks-key-alias androiddebugkey --out OrbTV-1.2.0.apk build/aligned.apk
CheckBuild
& "$bt\apksigner.bat" verify --verbose OrbTV-1.2.0.apk
CheckBuild

