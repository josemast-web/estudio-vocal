param([switch]$Pruebas, [switch]$SoloNativo, [switch]$ConInternet)
$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot
$env:ANDROID_HOME = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { Join-Path $env:LOCALAPPDATA 'Android/Sdk' }
$env:JAVA_HOME = if ($env:JAVA_HOME) { $env:JAVA_HOME } else { 'C:/Program Files/Android/Android Studio/jbr' }
$gradle = Join-Path $PSScriptRoot 'gradlew.bat'
$network = @()
if (!$ConInternet) { $network += '--offline' }
[string[]]$tasks = if ($SoloNativo) { @(':app:externalNativeBuildRelease') }
    elseif ($Pruebas) { @('assembleDebug','assembleDebugAndroidTest','assembleRelease') }
    else { @('assembleRelease') }
& $gradle @network --no-daemon --max-workers=1 @tasks
if ($LASTEXITCODE) { throw 'Compilación Android' }
