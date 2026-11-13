<#
.SYNOPSIS
    运行 AI-TDC 评测集
.DESCRIPTION
    1. 加载项目自带 JDK / Maven 环境
    2. 在后端目录执行 package，确保使用最新代码
    3. 通过 java -jar 进入 CLI 模式执行 eval，避免误走 Web 模式
.USAGE
    pwsh -File .\scripts\run-eval.ps1 -Suite chat-smoke -Limit 5 -Offline
#>

param(
    [string]$Suite,
    [string]$SuiteFile,
    [int]$Limit = 0,
    [switch]$Offline,
    [string]$Token,
    [switch]$SkipPackage
)

$ErrorActionPreference = "Stop"
# 本脚本位于 ai-tdc\scripts\ 下，项目根目录 = 脚本所在目录的上一级
$ScriptDir = if ($PSScriptRoot) { $PSScriptRoot } else { Split-Path -Parent $PSCommandPath }
$ProjectRoot = Split-Path -Parent $ScriptDir
$BackendDir = Join-Path $ProjectRoot "ai-tdc-backend"
$JarPath = Join-Path $BackendDir "target\ai-tdc-backend-0.0.1-SNAPSHOT.jar"
$JdkPath = Join-Path $ProjectRoot ".tools\jdk-25"
$JavaPath = Join-Path $JdkPath "bin\java.exe"
$MavenHome = "D:\maven\apache-maven-3.9.11"
$MavenPath = Join-Path $MavenHome "bin\mvn.cmd"

Write-Host "===== AI-TDC Eval =====" -ForegroundColor Cyan
Write-Host "  Project   = $ProjectRoot" -ForegroundColor Gray
Write-Host "  Java exe  = $JavaPath" -ForegroundColor Gray

if (-not (Test-Path $BackendDir)) {
    throw "Backend directory not found: $BackendDir"
}
if (-not (Test-Path $JavaPath)) {
    throw "Java not found: $JavaPath"
}
if (-not (Test-Path $MavenPath)) {
    throw "Maven not found: $MavenPath"
}

# 显式锁定工具链，避免当前会话的 java/mvn 污染编译和运行结果
$env:JAVA_HOME = $JdkPath
$env:MAVEN_HOME = $MavenHome
$env:PATH = "$JdkPath\bin;$MavenHome\bin;$env:PATH"

Write-Host "  Maven     = $MavenPath" -ForegroundColor Gray

Push-Location $BackendDir
try {
    if ($Suite -and $SuiteFile) {
        throw "Suite and SuiteFile cannot be used together"
    }

    if (-not $SkipPackage) {
        Write-Host "`n[1/3] Packaging backend..." -ForegroundColor Cyan
        $packageCommand = @"
. '$ScriptDir\env.ps1' | Out-Null
Set-Location '$BackendDir'
mvn '-DskipTests' '-Dmaven.compiler.encoding=UTF-8' package
exit `$LASTEXITCODE
"@
        & powershell.exe -NoProfile -ExecutionPolicy Bypass -Command $packageCommand
        if ($LASTEXITCODE -ne 0) {
            throw "Maven package failed with exit code $LASTEXITCODE"
        }
    } else {
        Write-Host "`n[1/3] Skip package as requested" -ForegroundColor Yellow
    }

    if (-not (Test-Path $JarPath)) {
        throw "Jar not found: $JarPath"
    }

    Write-Host "`n[2/3] Preparing eval arguments..." -ForegroundColor Cyan
    $javaArgs = @(
        "-Dspring.profiles.active=local",
        "-Dfile.encoding=UTF-8",
        "-Dstdout.encoding=UTF-8",
        "-Dstderr.encoding=UTF-8",
        "-jar",
        $JarPath,
        "eval"
    )

    if ($Suite) {
        $javaArgs += @("--suite", $Suite)
        Write-Host "  Suite      = $Suite" -ForegroundColor Gray
    } elseif ($SuiteFile) {
        $resolvedSuiteFile = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($SuiteFile)
        $javaArgs += @("--file", $resolvedSuiteFile)
        Write-Host "  Suite file = $resolvedSuiteFile" -ForegroundColor Gray
    } else {
        Write-Host "  Suite      = chat-smoke" -ForegroundColor Gray
    }

    if ($Limit -gt 0) {
        $javaArgs += @("--limit", "$Limit")
        Write-Host "  Limit      = $Limit" -ForegroundColor Gray
    } else {
        Write-Host "  Limit      = all" -ForegroundColor Gray
    }

    if ($Offline) {
        $javaArgs += "--offline"
        Write-Host "  Offline    = true" -ForegroundColor Gray
    } else {
        Write-Host "  Offline    = false" -ForegroundColor Gray
    }

    # 在线真实链路用例（case 带 preset）需要 token 反查身份：动态工具挂载与 exportData 导出依赖
    if ($Token) {
        $javaArgs += @("--token", $Token)
        Write-Host "  Token      = 已提供" -ForegroundColor Gray
    }

    Write-Host "`n[3/3] Running eval..." -ForegroundColor Cyan
    & $JavaPath @javaArgs
    if ($LASTEXITCODE -ne 0) {
        throw "Eval exited with code $LASTEXITCODE"
    }
} finally {
    Pop-Location
}
