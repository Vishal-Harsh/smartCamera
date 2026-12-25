param([switch]$Online,[switch]$AutoStart)
$ErrorActionPreference='Stop'
$snapshot=Join-Path $PSScriptRoot 'baseline26'
Set-Location -LiteralPath $snapshot
$progressFile=Join-Path $snapshot 'build\release-2.6-status.txt'
function Write-ReleaseStage([string]$Stage) {
    Set-Content -LiteralPath $progressFile -Value $Stage -Encoding UTF8
}
New-Item -ItemType Directory -Path (Join-Path $snapshot 'build') -Force | Out-Null
Write-ReleaseStage 'Starting checks' 
if((Get-Content app/build.gradle -Raw) -notmatch "versionName\s*=\s*'2.6'"){throw "Workspace is not version 2.6"}
$local=$env:LOCALAPPDATA
$sdk=if($env:ANDROID_HOME){$env:ANDROID_HOME}else{Join-Path $local 'Android\Sdk'}
$gradle=Join-Path $local 'smartCamera\tools\gradle-9.4.1\bin\gradle.bat'
$adb=Join-Path $sdk 'platform-tools\adb.exe'
# Windows PowerShell 5.1 represents redirected native stderr as ErrorRecord
# objects. Warnings must not terminate a successful build.
function Invoke-CheckedNative {
    param([string]$Program,[string[]]$NativeArgs,[string]$Operation,[string]$LogPath)
    if($Operation -ne 'ADB'){Write-ReleaseStage $Operation}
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
Invoke-CheckedNative -Program $gradle -NativeArgs $gradleArgs -Operation 'Android build and lint' -LogPath 'checks-2.6.log'
$launch=$null
$ownedSerial='emulator-5580'
try {
# Optional one-instance startup of the existing disposable AVD. No changes to AVD configuration.
if($AutoStart){
    $initial=@(Invoke-CheckedNative -Program $adb -NativeArgs @('devices') -Operation 'ADB')
    $known=@($initial | Where-Object {$_ -match '^emulator-\d+\s+\S+'})
    $running=@(Get-Process -Name 'emulator','qemu-system-x86_64','qemu-system-aarch64' -ErrorAction SilentlyContinue)
    if($known.Count -gt 1){throw 'Multiple emulators detected. Close duplicates normally; no process was stopped.'}
    if($known.Count -eq 0 -and $running.Count -eq 0){
        $emu=Join-Path $sdk 'emulator\emulator.exe'
        $avds=@(Invoke-CheckedNative -Program $emu -NativeArgs @('-list-avds') -Operation 'List virtual devices')
        if($avds -notcontains 'Medium_Phone_API_37.0'){throw 'Known disposable AVD not found. Open your test virtual device in Android Studio.'}
        Write-Host 'Starting one existing test AVD with two virtual CPU cores and no audio. No data wipe or system setting change.'
        $launch=Start-Process -PassThru -FilePath $emu -ArgumentList @('-port','5580','-avd','Medium_Phone_API_37.0','-cores','2','-no-audio','-no-window','-no-snapshot-save') -WindowStyle Hidden -RedirectStandardOutput (Join-Path $snapshot 'emulator-start-2.6.log') -RedirectStandardError (Join-Path $snapshot 'emulator-start-2.6-errors.log')
    }else{Write-Host 'An emulator is already present or starting. Reusing it; no duplicate will be launched.'}
}
# A cold boot can advertise an offline emulator for a few minutes.
# Never select a physical phone or select between multiple emulators.
Write-ReleaseStage 'Waiting for Android'
$serial=$null
for($attempt=0;$attempt -lt 48;$attempt++){
    $devices=@(Invoke-CheckedNative -Program $adb -NativeArgs @('devices') -Operation 'ADB')
    $all=@($devices | ForEach-Object {if($_ -match '^(emulator-\d+)\s+\S+'){$Matches[1]}})
    if($all.Count -gt 1){throw 'Close all but one disposable emulator. Physical devices will not be modified.'}
    if($all.Count -eq 1){
        $candidate=$all[0]
        if($launch -and $candidate -ne $ownedSerial){throw 'Unexpected virtual device. No installation attempted.'}
        $onlineRows=@($devices | Where-Object {$_ -match ('^'+[regex]::Escape($candidate)+'\s+device\s*$')})
        if($onlineRows.Count -eq 1){
            try{$boot=(& $adb -s $candidate shell getprop sys.boot_completed 2>$null)}catch{$boot=''}
            if(($boot -join '').Trim() -eq '1'){$serial=$candidate;break}
        }
    }
    if($attempt % 4 -eq 0){Write-Host 'Waiting for exactly one booted disposable emulator...'}
    Start-Sleep -Seconds 5
}
if(!$serial){throw 'Start exactly one disposable Android emulator and wait for its home screen. Physical devices will not be modified.'}
$installedPackages=@(Invoke-CheckedNative -Program $adb -NativeArgs @('-s',$serial,'shell','pm','list','packages','--user','current','--show-versioncode','in.smartcamera.photo.full') -Operation 'Check installed smartCamera version')
foreach($package in $installedPackages){
    if($package -match '^package:in\.smartcamera\.photo\.full\s+versionCode:(\d+)\s*$'){
        $installedVersion=[long]$Matches[1]
        if($installedVersion -gt 26){
            throw "Emulator $serial already has smartCamera version code $installedVersion. Close it and run the 2.6 checks on a clean disposable emulator. No APK was installed."
        }
    }
}
Invoke-CheckedNative -Program $adb -NativeArgs @('-s',$serial,'install','-r','-g','app/build/outputs/apk/debug/app-debug.apk') -Operation 'Debug APK install (emulator only)'
Invoke-CheckedNative -Program $adb -NativeArgs @('-s',$serial,'install','-r','app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk') -Operation 'Test APK install (emulator only)'
Invoke-CheckedNative -Program $adb -NativeArgs @('-s',$serial,'shell','am','instrument','-w','-r','in.smartcamera.photo.full.test/in.smartcamera.photo.Smoke') -Operation 'Emulator smoke tests' -LogPath 'emulator-checks-2.6.log'
$result=@(Get-Content -LiteralPath 'emulator-checks-2.6.log')
if(($result -join ' ') -notmatch 'INSTRUMENTATION_CODE: -1' -or ($result -join ' ') -match 'INSTRUMENTATION_RESULT: error='){throw 'Emulator smoke test failed. No personal release published.'}
foreach($check in @('controlled HDR and recovery','Photo','Night','HDR','Portrait','Glass','Super-resolution photo','Look capture pair','Pro JPEG','Gallery and photo viewer','Gallery exact deletion','Film GPU preview shader','Reference optical and ink effects','Local filter tables','Live look switching')){
    if(($result -join ' ') -notmatch ('INSTRUMENTATION_RESULT: '+[regex]::Escape($check)+'=')){throw "Missing smoke result: $check"}
}
 } finally {
    # Only close the headless AVD started by this invocation. Leave any pre-existing emulator alone.
    if($launch -and !$launch.HasExited){
        try{
            $avdName=@(& $adb -s $ownedSerial emu avd name 2>$null)
            if($avdName -contains 'Medium_Phone_API_37.0'){
                & $adb -s $ownedSerial emu kill | Out-Null
                Write-Host 'Requested normal shutdown of this test emulator.'
            }
        }catch{Write-Warning 'Could not confirm automatic emulator shutdown.'}
    }
}
Invoke-CheckedNative -Program python -NativeArgs @('build_windows.py','--personal','--no-open') -Operation 'Personal release build and signature'
Write-Host 'Verified release in dist/smartCamera-2.6.apk'
if(!(Test-Path -LiteralPath 'dist/smartCamera-2.6-arm64.apk')){
    Invoke-CheckedNative -Program python -NativeArgs @('build_arm64.py') -Operation 'ARM64 optimized release'
}

$downloads=Join-Path $env:USERPROFILE 'Downloads'
foreach($name in @('smartCamera-2.6-arm64.apk','smartCamera-2.6.apk')){
    $release=Join-Path $snapshot ('dist\'+$name)
    if(Test-Path -LiteralPath $downloads){
        $copy=Join-Path $downloads $name
        try{
            if(!(Test-Path -LiteralPath $copy)){Copy-Item -LiteralPath $release -Destination $copy}
            if((Get-FileHash -LiteralPath $copy).Hash -eq (Get-FileHash -LiteralPath $release).Hash){
                Write-Host "Also available in $copy"
            }else{Write-Warning 'Existing different Downloads copy preserved.'}
        }catch{Write-Warning "Download copy unavailable: $_"}
    }
}
Write-ReleaseStage 'Finished'
