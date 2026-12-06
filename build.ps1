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

    $jar = Join-Path $root "target\MoBoxGame-VIP.jar"
    if (-not (Test-Path -LiteralPath $jar)) {
        throw "找不到构建产物：$jar"
    }
    $badSource = Get-ChildItem -LiteralPath (Join-Path $root "src\main\java") -Recurse -File -Filter *.java |
        Select-String -SimpleMatch "new MoBoxGameLib"
    if ($badSource) {
        throw "VIP 必须通过 ServicesManager 获取 LibApi，不能 new MoBoxGameLib"
    }
    $badYamlSource = Get-ChildItem -LiteralPath (Join-Path $root "src\main\java") -Recurse -File -Filter *.java |
        Select-String -Pattern "org\.yaml\.snakeyaml|new Yaml\(|SafeConstructor"
    if ($badYamlSource) {
        throw "VIP 不得直接依赖 SnakeYAML，请使用 new YamlConfig(path) 或 YamlConfigService"
    }

    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip = [System.IO.Compression.ZipFile]::OpenRead($jar)
    try {
        $libEntry = $zip.Entries | Where-Object {
            $_.FullName.StartsWith("org/moboxmc/MoBoxGame/Lib/")
        } | Select-Object -First 1
        if ($libEntry) {
            throw "VIP JAR 不得包含共享 Lib 类：$($libEntry.FullName)"
        }
        $yamlEntry = $zip.Entries | Where-Object {
            $_.FullName.StartsWith("org/yaml/snakeyaml/")
        } | Select-Object -First 1
        if ($yamlEntry) {
            throw "VIP JAR 不得包含 SnakeYAML 类：$($yamlEntry.FullName)"
        }
        $pluginEntry = $zip.GetEntry("plugin.yml")
        if (-not $pluginEntry) {
            throw "VIP JAR 缺少 plugin.yml"
        }
        $reader = New-Object System.IO.StreamReader($pluginEntry.Open(), [System.Text.Encoding]::UTF8)
        try {
            $pluginText = $reader.ReadToEnd()
            if ($pluginText -notmatch "(?m)^depend:\s*\[[^\]]*MoBoxGame-Lib") {
                throw "plugin.yml 缺少 depend: [MoBoxGame-Lib]"
            }
        } finally {
            $reader.Dispose()
        }
        if (-not $zip.GetEntry("com/mysql/jdbc/Driver.class")) {
            throw "VIP JAR 缺少 MySQL 驱动"
        }
        if ($zip.GetEntry("net/luckperms/api/LuckPerms.class") -or $zip.GetEntry("org/bukkit/Bukkit.class")) {
            throw "VIP JAR 包含应保持 provided 的 API"
        }
    } finally {
        $zip.Dispose()
    }

    Write-Host "构建完成：target/MoBoxGame-VIP.jar"
    Write-Host "JAR 检查通过：未打包 Lib/SnakeYAML/Spigot/LuckPerms，MySQL 驱动存在，依赖声明正确"
} finally {
    Pop-Location
}