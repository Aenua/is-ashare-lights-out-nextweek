param(
    [string]$Device = "",
    [switch]$UniversalAbi
)

$ErrorActionPreference = "Stop"
$sw = [System.Diagnostics.Stopwatch]::StartNew()

if (-not $env:JAVA_HOME -or -not (Test-Path "$env:JAVA_HOME\bin\java.exe")) {
    $picoJdk = Join-Path $env:USERPROFILE ".pico\primer-cli\jdk\jdk-21.0.13.1+2"
    if (Test-Path "$picoJdk\bin\java.exe") {
        $env:JAVA_HOME = $picoJdk
    }
}
if (-not $env:ANDROID_HOME) {
    $defaultSdk = Join-Path $env:LOCALAPPDATA "Android\Sdk"
    if (Test-Path $defaultSdk) {
        $env:ANDROID_HOME = $defaultSdk
    }
}

Push-Location $PSScriptRoot
try {
    $abiArg = if ($UniversalAbi) { "-PtargetAbi=all" } else { "-PtargetAbi=arm64-v8a" }
    Write-Host ">>> [1/2] Warm Incremental Build ($abiArg)..."
    & ".\gradlew.bat" assembleDebug --daemon $abiArg --console=plain
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

    $apk = Join-Path $PSScriptRoot "app\build\outputs\apk\debug\app-debug.apk"
    $pkg = "com.aenua.lightsout.xr"

    Write-Host ">>> [2/2] Fast Deploy & Launch on Headset (no view reset, no screenshot)..."
    if ($Device) {
        & pico-cli.cmd app stop $pkg --device $Device
        & pico-cli.cmd app install $apk --replace --device $Device
        if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
        & pico-cli.cmd app launch $pkg --device $Device
    } else {
        & pico-cli.cmd app stop $pkg
        & pico-cli.cmd app install $apk --replace
        if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
        & pico-cli.cmd app launch $pkg
    }
    $sw.Stop()
    Write-Host (">>> Done in {0:F1} s!" -f $sw.Elapsed.TotalSeconds)
} finally {
    Pop-Location
}
