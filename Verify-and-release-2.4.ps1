param([switch]$Online)
$ErrorActionPreference='Stop'
Set-Location -LiteralPath $PSScriptRoot
if((Get-Content app/build.gradle -Raw) -notmatch "versionName\s*=\s*'2.4'"){throw "Workspace is not version 2.4"}
$local=$env:LOCALAPPDATA
$sdk=if($env:ANDROID_HOME){$env:ANDROID_HOME}else{Join-Path $local 'Android\Sdk'}
$gradle=Join-Path $local 'smartCamera\tools\gradle-9.4.1\bin\gradle.bat'
$adb=Join-Path $sdk 'platform-tools\adb.exe'
# Windows PowerShell 5.1 represents redirected native stderr as ErrorRecord
# objects. Warnings must not terminate a successful build.
function Invoke-CheckedNative {
    param([string]$Program,[string[]]$NativeArgs,[string]$Operation,[string]$LogPath)
    $ErrorActionPreference='Continue'
    $PSNativeCommandUseErrorActionPreference=$false
    if(!(Get-Command -Name $Program -ErrorAction SilentlyContinue)){throw "Command not found: $Program"}
    if($LogPath){
        & $Program @NativeArgs 2>&1 | ForEach-Object { $_.ToString() } | Tee-Object -FilePath $LogPath -ErrorAction Stop
    }else{
        & $Program @NativeArgs 2>&1 | ForEach-Object { $_.ToString() }
    }
    $code=$LASTEXITCODE
    if($code -ne 0){throw "$Operation failed (exit $code)"}
}
if(!(Test-Path -LiteralPath $gradle)){throw 'Installed Gradle distribution missing'}
if(!(Test-Path -LiteralPath $adb)){throw 'Android SDK platform-tools missing'}
$env:ANDROID_HOME=$sdk
$env:ANDROID_SDK_ROOT=$sdk
Invoke-CheckedNative -Program python -NativeArgs @('verify.py') -Operation 'Offline checks'
$gradleArgs=@('--no-daemon','--max-workers=2','--console=plain',':app:assembleDebug',':app:assembleDebugAndroidTest',':app:lintDebug')
if(!$Online){$gradleArgs=@('--offline')+$gradleArgs}
Invoke-CheckedNative -Program $gradle -NativeArgs $gradleArgs -Operation 'Android build and lint' -LogPath 'checks-2.4.log'
$devices=@(Invoke-CheckedNative -Program $adb -NativeArgs @('devices') -Operation 'ADB')
$emulators=@($devices | ForEach-Object {if($_ -match '^(emulator-\d+)\s+device\s*$'){$Matches[1]}})
if($emulators.Count -ne 1){throw 'Start exactly one disposable Android emulator and wait for its home screen. Physical devices will not be modified.'}
$serial=$emulators[0]
Invoke-CheckedNative -Program $adb -NativeArgs @('-s',$serial,'install','-r','-g','app/build/outputs/apk/debug/app-debug.apk') -Operation 'Debug APK install (emulator only)'
Invoke-CheckedNative -Program $adb -NativeArgs @('-s',$serial,'install','-r','app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk') -Operation 'Test APK install (emulator only)'
Invoke-CheckedNative -Program $adb -NativeArgs @('-s',$serial,'shell','am','instrument','-w','-r','in.smartcamera.photo.full.test/in.smartcamera.photo.Smoke') -Operation 'Emulator smoke tests' -LogPath 'emulator-checks-2.4.log'
$result=@(Get-Content -LiteralPath 'emulator-checks-2.4.log')
if(($result -join ' ') -notmatch 'INSTRUMENTATION_CODE: -1' -or ($result -join ' ') -match 'INSTRUMENTATION_RESULT: error='){throw 'Emulator smoke test failed. No personal release published.'}
foreach($check in @('controlled HDR and recovery','Photo','Night','HDR','Portrait','Glass','Super-resolution photo','Look capture pair','Pro JPEG','Gallery and photo viewer','Gallery exact deletion','Film GPU preview shader')){
    if(($result -join ' ') -notmatch ('INSTRUMENTATION_RESULT: '+[regex]::Escape($check)+'=')){throw "Missing smoke result: $check"}
}
Invoke-CheckedNative -Program python -NativeArgs @('build_windows.py','--personal','--no-open') -Operation 'Personal release build and signature'
Write-Host 'Verified release in dist/smartCamera-2.4.apk'

$downloads=Join-Path $env:USERPROFILE 'Downloads'
$release=Join-Path $PSScriptRoot 'dist\smartCamera-2.4.apk'
if(Test-Path -LiteralPath $downloads){
    $copy=Join-Path $downloads 'smartCamera-2.4.apk'
    try{
        if(!(Test-Path -LiteralPath $copy)){Copy-Item -LiteralPath $release -Destination $copy}
        if((Get-FileHash -LiteralPath $copy).Hash -eq (Get-FileHash -LiteralPath $release).Hash){
            Write-Host "Also available in $copy"
        }else{Write-Warning 'Existing different Downloads copy preserved.'}
    }catch{Write-Warning "Download copy unavailable: $_"}
}
