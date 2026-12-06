param(
    [switch]$SkipTests
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
$mvn = Join-Path $root "mvnw.cmd"

Write-Host "==== MoBoxGame-VIP 构建 ===="
if (-not (Test-Path -LiteralPath $mvn)) {
    Write-Host "找不到 Maven Wrapper：$mvn"
    exit 1
}

$localRepo = Join-Path (Split-Path -Parent $root) ".m2repo"
Push-Location $root
try {
    if ($SkipTests) {
        & $mvn -B "-Dmaven.repo.local=$localRepo" clean package -DskipTests
    } else {
        & $mvn -B "-Dmaven.repo.local=$localRepo" clean package
    }
    if ($LASTEXITCODE -ne 0) {
        Write-Host "构建失败，退出码：$LASTEXITCODE"
        exit $LASTEXITCODE
    }
    Write-Host "构建完成：target/MoBoxGame-VIP.jar"
} finally {
    Pop-Location
}