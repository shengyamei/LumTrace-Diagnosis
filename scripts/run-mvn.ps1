# LumTrace Maven 包装脚本（成员C / W4）
#
# 背景：PowerShell 5.1 在交互式命令行把 "-Dspring-boot.run.profiles=h2" 这类参数
# 拆坏（报 Unknown lifecycle phase ".run.profiles=h2"）。本脚本在脚本块内用数组
# 传参，规避该问题；比放在 target/ 下更可靠（mvn clean 不会删除 scripts/）。
#
# 用法：
#   powershell -NoProfile -ExecutionPolicy Bypass -File scripts/run-mvn.ps1 -MvnArgs "-o test"
#   powershell -NoProfile -ExecutionPolicy Bypass -File scripts/run-mvn.ps1 -MvnArgs "-o spring-boot:run -Dspring-boot.run.profiles=h2"

param(
    [Parameter(Mandatory = $true)]
    [string]$MvnArgs
)

$root = Split-Path $PSScriptRoot -Parent
$mvnw = Join-Path $root 'mvnw.cmd'
$argList = $MvnArgs -split '\s+' | Where-Object { $_ -ne '' }

Push-Location $root
try {
    & $mvnw @argList
    exit $LASTEXITCODE
} finally {
    Pop-Location
}
