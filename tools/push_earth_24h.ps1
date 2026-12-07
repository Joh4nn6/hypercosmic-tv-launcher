param(
    [string]$TvIp = ""
)

$ErrorActionPreference = "Stop"
if (-not $TvIp) {
    $TvIp = if ($env:TV_HOST) { $env:TV_HOST } else { Read-Host "Ingresa IP:Puerto ADB de tu Android TV (ej. 192.168.1.X:5555)" }
}

$SdkRoots = @()
if ($env:ANDROID_HOME) { $SdkRoots += (Join-Path $env:ANDROID_HOME "platform-tools\adb.exe") }
if ($env:ANDROID_SDK_ROOT) { $SdkRoots += (Join-Path $env:ANDROID_SDK_ROOT "platform-tools\adb.exe") }
if ($env:LOCALAPPDATA) { $SdkRoots += (Join-Path $env:LOCALAPPDATA "Android\Sdk\platform-tools\adb.exe") }
$WorkspaceParent = Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
if ($WorkspaceParent) { $SdkRoots += (Join-Path $WorkspaceParent "android-sdk\platform-tools\adb.exe") }
$CmdAdb = Get-Command adb -ErrorAction SilentlyContinue
if ($CmdAdb) { $SdkRoots += $CmdAdb.Source }

$Adb = $SdkRoots | Where-Object { -not [string]::IsNullOrWhiteSpace($_) -and (Test-Path -LiteralPath $_) } | Select-Object -First 1
if (-not $Adb) { throw "No se encontro adb.exe. Agrega platform-tools al PATH o define ANDROID_HOME." }

$WallDir = Join-Path (Split-Path $PSScriptRoot -Parent) "wallpapers\earth_24h"
$Files = Get-ChildItem -Path $WallDir -Filter "tierra_*.jpg" | Sort-Object Name
if ($Files.Count -eq 0) { throw "No se encontraron archivos tierra_*.jpg en $WallDir" }

Write-Host "Conectando a $TvIp..."
& $Adb connect $TvIp | Out-Null
Start-Sleep -Seconds 1
& $Adb -s $TvIp shell "mkdir -p /sdcard/Android/data/com.gathin.tvhome/files" | Out-Null

$idx = 0
foreach ($f in $Files) {
    $idx++
    Write-Host ("[{0}/{1}] Enviando {2}..." -f $idx, $Files.Count, $f.Name)
    & $Adb -s $TvIp push $f.FullName "/sdcard/Android/data/com.gathin.tvhome/files/$($f.Name)" | Out-Null
}
Write-Host "Listo! 24 texturas solares de la Tierra instaladas en la TV."
