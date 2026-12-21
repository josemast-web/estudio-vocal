# Windows PowerShell 5.1+. Los datos ADB se quedan en la red local.
[CmdletBinding()]
param([string]$Adb, [string]$Equipo, [string]$Vincular)
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
$paquete = 'local.estudiovocal.prueba'
$informe = Join-Path $PSScriptRoot ("resultado-{0}.txt" -f (Get-Date -Format 'yyyyMMdd-HHmmss'))
$app = Join-Path $PSScriptRoot 'app-debug.apk'
$tests = Join-Path $PSScriptRoot 'app-debug-androidTest.apk'
if (!(Test-Path $app) -or !(Test-Path $tests)) { throw 'Extrae todo el ZIP antes de abrir Probar.cmd.' }

function Get-PlatformTools {
    $instalado = Get-Command adb.exe -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($instalado) { return $instalado.Source }
    $sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
    if (Test-Path $sdk) { return $sdk }
    Write-Host 'Hace falta Android Platform-Tools de Google para conectar el telefono.'
    Write-Host 'Licencia: https://developer.android.com/studio/terms'
    if ((Read-Host 'Aceptas la licencia y la descarga local de 8 MB? (S/N)') -notmatch '^s$') { throw 'Descarga cancelada.' }
    $destino = Join-Path $PSScriptRoot 'herramientas'
    $zip = Join-Path $PSScriptRoot 'platform-tools.zip'
    [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
    Invoke-WebRequest -UseBasicParsing 'https://dl.google.com/android/repository/platform-tools_r37.0.3-win.zip' -OutFile $zip
    if ((Get-FileHash $zip -Algorithm SHA256).Hash -ne '89d108360a3bf2924d3bea837239edaccc22fd6ff5befd3787c4348a9fe4f09d') {
        throw 'Descarga de ADB no verificada.'
    }
    Expand-Archive -LiteralPath $zip -DestinationPath $destino -Force
    return Join-Path $destino 'platform-tools\adb.exe'
}

function Test-LocalEndpoint([string]$Direccion) {
    if ($Direccion -notmatch '^(10\.|192\.168\.|172\.(1[6-9]|2[0-9]|3[01])\.)' -or
        $Direccion -notmatch '^(\d{1,3}(?:\.\d{1,3}){3}):(\d{1,5})$') { throw 'Usa la IPv4 privada y puerto que muestra Android, por ejemplo 192.168.1.15:37083.' }
    if ([int]$Matches[2] -notin 1..65535 -or ![ipaddress]::TryParse($Matches[1],[ref]$null)) { throw 'IP o puerto incorrecto.' }
}

if (!$Adb) { $Adb = Get-PlatformTools }
function Invoke-Phone {
    $salida = & $Adb -s $Equipo @args
    if ($LASTEXITCODE -ne 0) { throw "Fallo de ADB. $salida" }
    return $salida
}
Write-Host 'Conecta PC y telefono a la misma Wi-Fi. Abre Opciones de desarrollador > Depuracion inalambrica.'
if (!$Equipo -and !$Vincular) {
    $Vincular = Read-Host 'En Vincular con codigo, escribe IP:puerto de vinculacion (Enter si ya vinculaste este PC)'
}
if ($Vincular) {
    Test-LocalEndpoint $Vincular
    Write-Host 'Introduce el codigo solo aqui, cuando lo pida ADB.'
    & $Adb pair $Vincular
    if ($LASTEXITCODE -ne 0) { throw 'No se pudo vincular. Solicita otro codigo.' }
}
if (!$Equipo) { $Equipo = Read-Host 'Vuelve a Depuracion inalambrica. Escribe la IP:puerto de conexion de la pantalla principal' }
Test-LocalEndpoint $Equipo
if ($Equipo -eq $Vincular) { throw 'El puerto de conexion es distinto al de vinculacion.' }
$previo = (& $Adb devices) -match ('^' + [regex]::Escape($Equipo) + '\s+device$')
$revocar = $false
try {
    & $Adb connect $Equipo
    if ($LASTEXITCODE -ne 0 -or (Invoke-Phone get-state) -ne 'device') { throw 'No hay conexion ADB con el telefono.' }
    $modelo = Invoke-Phone shell getprop ro.product.model
    Write-Host "Telefono: $modelo. Cierra la app de prueba y deja el telefono desbloqueado."
    Write-Host 'Se instalaran los dos APK de prueba sin borrar sesiones. Desconecta los audifonos y usa volumen medio.'
    Write-Host 'El microfono se abrira unos segundos. Tras 4 pulsos canta dos segundos y luego guarda silencio para la calibracion.'
    Write-Host 'La prueba elimina la toma temporal al finalizar. No envia audio ni informes por internet.'
    if ((Read-Host 'Iniciar en este telefono? (S/N)') -notmatch '^s$') { throw 'Prueba cancelada.' }
    foreach ($archivo in @($app,$tests)) {
        $instalacion = Invoke-Phone install -r -t $archivo
        if (!($instalacion -match '^Success')) { throw "No se pudo instalar $archivo. $instalacion" }
    }
    $permisos = Invoke-Phone shell dumpsys package $paquete
    if (!($permisos -match 'android.permission.RECORD_AUDIO: granted=true')) {
        Invoke-Phone shell pm grant $paquete android.permission.RECORD_AUDIO
        $revocar = $true
    }
    "Estudio Vocal - $modelo - $(Get-Date -Format s)" | Set-Content $informe -Encoding UTF8
    foreach ($prueba in @('hardware','motor')) {
        Write-Host "Ejecutando $prueba..."
        $resultado = Invoke-Phone shell am instrument -w -r -e suite $prueba "$paquete.test/local.estudiovocal.Probe"
        $resultado | Add-Content $informe -Encoding UTF8
        $resultado | Write-Host
        $marca = if ($prueba -eq 'hardware') {'HARDWARE_OK'} else {'PRUEBAS_OK'}
        if (!($resultado -match $marca) -or !($resultado -match '^INSTRUMENTATION_CODE: -1$')) {
            throw "Fallo en $prueba. Revisa el informe."
        }
    }
    Write-Host 'Pruebas completadas correctamente.'
} finally {
    if (Test-Path $informe) { Write-Host "Informe local: $informe" }
    if ($revocar) { & $Adb -s $Equipo shell pm revoke $paquete android.permission.RECORD_AUDIO }
    if (!$previo) { & $Adb disconnect $Equipo }
    Write-Host 'Puedes desactivar la depuracion inalambrica en el telefono.'
}
