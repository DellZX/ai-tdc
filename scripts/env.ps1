# ai-tdc 项目本地环境隔离脚本
# 用法: . .\scripts\env.ps1  (dot-source 到当前 PowerShell 会话)
# 此脚本只修改当前会话的环境变量，不影响系统全局配置

# 本脚本位于 ai-tdc\scripts\ 下，项目根目录 = 脚本所在目录的上一级
$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$projectRoot = Split-Path -Parent $scriptDir

# === JDK ===
# 优先使用项目本地 JDK 25（下载完成后），否则回退到系统 JDK 17
$localJdk25 = Join-Path $projectRoot ".tools\jdk-25"
$localJdk21 = Join-Path $projectRoot ".tools\jdk-21"

if (Test-Path $localJdk25) {
    $env:JAVA_HOME = $localJdk25
} elseif (Test-Path $localJdk21) {
    $env:JAVA_HOME = $localJdk21
} else {
    $env:JAVA_HOME = "D:\jdk17"
}
Write-Host "[ai-tdc] JAVA_HOME = $env:JAVA_HOME" -ForegroundColor Cyan

# 将 JDK bin 前置到 PATH（仅当前会话）
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"

# === Maven ===
# 使用系统已有的 Maven 3.9.11（不修改其配置）
$env:MAVEN_HOME = "D:\maven\apache-maven-3.9.11"
if (Test-Path $env:MAVEN_HOME) {
    $env:PATH = "$env:MAVEN_HOME\bin;$env:PATH"
    Write-Host "[ai-tdc] MAVEN_HOME = $env:MAVEN_HOME" -ForegroundColor Cyan
}

# === Node.js ===
# 使用系统已有的 Node.js v22（无需额外安装）
Write-Host "[ai-tdc] Node.js = $(node -v)" -ForegroundColor Cyan

# === 验证 ===
Write-Host ""
Write-Host "=== Environment Check ===" -ForegroundColor Green
& java -version
Write-Host ""
& mvn -version
Write-Host ""
Write-Host "[ai-tdc] Environment ready. This session is isolated." -ForegroundColor Green
