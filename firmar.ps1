$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot
$env:JAVA_HOME = if ($env:JAVA_HOME) { $env:JAVA_HOME } else { 'C:/Program Files/Android/Android Studio/jbr' }
$jdk = Join-Path $env:JAVA_HOME 'bin'
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { Join-Path $env:LOCALAPPDATA 'Android/Sdk' }
$signer = Join-Path $sdk 'build-tools/36.0.0/apksigner.bat'
$inputApk = 'app/build/outputs/apk/release/app-release-unsigned.apk'
if (!(Test-Path -LiteralPath $inputApk)) { throw 'Primero ejecuta compilar.ps1' }
$metadata = Get-Content -LiteralPath 'app/build/outputs/apk/release/output-metadata.json' -Raw | ConvertFrom-Json
$version = ($metadata.elements | Where-Object outputFile -eq (Split-Path -Leaf $inputApk)).versionName
if ($version -notmatch '^\d+(\.\d+)+$') { throw 'Versión del APK no disponible' }
$folder = Join-Path $PSScriptRoot 'firma-local'
New-Item -ItemType Directory -Force $folder | Out-Null
$key = Join-Path $folder 'estudio.p12'
$secret = Join-Path $folder 'acceso-dpapi.txt'
if (!(Test-Path -LiteralPath $secret)) {
    if (Test-Path -LiteralPath $key) { throw 'Falta la contraseña de la clave existente.' }
    $bytes = New-Object byte[] 36
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    ConvertTo-SecureString ([Convert]::ToBase64String($bytes)) -AsPlainText -Force | ConvertFrom-SecureString | Set-Content -LiteralPath $secret
}
$secure = (Get-Content -LiteralPath $secret -Raw).Trim() | ConvertTo-SecureString
$env:ESTUDIO_VOCAL_SIGN = [Net.NetworkCredential]::new('', $secure).Password
try {
    if (!(Test-Path -LiteralPath $key)) {
        & "$jdk/keytool.exe" -genkeypair -keystore $key -storetype PKCS12 -alias estudio -keyalg RSA -keysize 3072 -validity 10000 -storepass:env ESTUDIO_VOCAL_SIGN -dname 'CN=Estudio Vocal Local'
        if ($LASTEXITCODE) { throw 'Error al crear la clave' }
    }
    $out = "entregas/EstudioVocal-$version-Android.apk"
    & $signer sign --ks $key --ks-pass env:ESTUDIO_VOCAL_SIGN --ks-key-alias estudio --out $out $inputApk
    if ($LASTEXITCODE) { throw 'Error de firma' }
    & $signer verify --verbose $out
    if ($LASTEXITCODE) { throw 'Firma inválida' }
    Get-FileHash -Algorithm SHA256 -LiteralPath $out | Select-Object -ExpandProperty Hash | Set-Content -LiteralPath "entregas/SHA256-$version.txt"
} finally { Remove-Item Env:ESTUDIO_VOCAL_SIGN -ErrorAction SilentlyContinue }
