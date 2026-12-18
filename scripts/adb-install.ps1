param(
    [Parameter(Mandatory = $true)]
    [string]$Ip,
    [int]$Port = 5555,
    [ValidateSet('armeabi-v7a', 'arm64-v8a')]
    [string]$Abi = 'armeabi-v7a',
    [ValidateSet('release', 'debug')]
    [string]$Variant = 'release'
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
. "$PSScriptRoot\env.ps1"

$apkPath = Join-Path $root "app\build\outputs\apk\$Variant\app-$Abi-$Variant.apk"
if (-not (Test-Path $apkPath)) {
    Write-Error "未找到 APK：$apkPath`n请先构建，例如：. .\scripts\env.ps1; .\gradlew.bat :app:assemble$(($Variant.Substring(0,1).ToUpper() + $Variant.Substring(1)))"
    exit 1
}

$target = "${Ip}:${Port}"
Write-Host "连接设备 $target ..."
& adb connect $target
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

Write-Host "安装 $apkPath ..."
& adb -s $target install -r $apkPath
exit $LASTEXITCODE
