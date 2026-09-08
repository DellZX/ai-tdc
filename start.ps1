<#
.SYNOPSIS
    AI-TDC one-click start script
.DESCRIPTION
    1. Stop processes on ports 8280 and 5173
    2. Start backend with local JDK 25 and Maven, config pulled from Nacos (ai-tdc-test.yaml, NACOS_NAMESPACE=test)
    3. Start frontend Vite dev server
    4. Wait until both services are ready and print logs and URLs
#>

$ErrorActionPreference = "Stop"
$ProjectRoot = Split-Path -Parent $MyInvocation.MyCommand.Path
$BackendPort = 8280
$FrontendPort = 5173
$LogDir = Join-Path $ProjectRoot ".logs"
$BackendLog = Join-Path $LogDir "backend.log"
$BackendErrLog = Join-Path $LogDir "backend.err.log"
$FrontendLog = Join-Path $LogDir "frontend.log"
$FrontendErrLog = Join-Path $LogDir "frontend.err.log"
$BackendRunner = Join-Path $LogDir "start-backend.ps1"
$FrontendRunner = Join-Path $LogDir "start-frontend.ps1"

function Stop-PortProcess($port) {
    $connections = Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue
    if (-not $connections) {
        Write-Host "  [OK]   Port $port is free" -ForegroundColor Green
        return
    }

    $pids = $connections | Select-Object -ExpandProperty OwningProcess -Unique
    foreach ($procId in $pids) {
        $proc = Get-Process -Id $procId -ErrorAction SilentlyContinue
        if ($proc) {
            Write-Host "  [Kill] Port $port <- PID $procId ($($proc.ProcessName))" -ForegroundColor Yellow
            Stop-Process -Id $procId -Force
        }
    }
}

function Clear-LogFile($path) {
    if (Test-Path $path) {
        Remove-Item $path -Force
    }
}

function Start-LoggedProcess($filePath, $arguments, $workingDirectory, $stdoutLog, $stderrLog) {
    # 静默后台执行：隐藏子 PowerShell 窗口，避免占用交互界面；日志重定向到文件
    return Start-Process `
        -FilePath $filePath `
        -ArgumentList $arguments `
        -WorkingDirectory $workingDirectory `
        -RedirectStandardOutput $stdoutLog `
        -RedirectStandardError $stderrLog `
        -WindowStyle Hidden `
        -PassThru
}

function Wait-Ready($url, $name, $process, $maxRetries = 60) {
    for ($i = 1; $i -le $maxRetries; $i++) {
        if ($process.HasExited) {
            Write-Host "  [ERROR] $name exited early, code: $($process.ExitCode)" -ForegroundColor Red
            return $false
        }

        try {
            $response = Invoke-WebRequest -Uri $url -UseBasicParsing -TimeoutSec 3 -ErrorAction Stop
            if ($response.StatusCode -lt 500) {
                Write-Host "  [OK]   $name is ready ($url)" -ForegroundColor Green
                return $true
            }
        } catch {
            $httpResponse = $_.Exception.Response
            if ($httpResponse -and [int]$httpResponse.StatusCode -lt 500) {
                Write-Host "  [OK]   $name is reachable ($url -> $([int]$httpResponse.StatusCode))" -ForegroundColor Green
                return $true
            }
        }

        Write-Host "  ...waiting for $name ($i/$maxRetries)" -ForegroundColor Gray
        Start-Sleep -Seconds 2
    }

    Write-Host "  [WARN] $name timed out, please check logs" -ForegroundColor Yellow
    return $false
}

Write-Host "===== AI-TDC Start =====" -ForegroundColor Cyan

Write-Host "`n[1/4] Cleaning old processes..." -ForegroundColor Cyan
Stop-PortProcess $BackendPort
Stop-PortProcess $FrontendPort
Start-Sleep -Seconds 1

Write-Host "`n[2/4] Preparing environment..." -ForegroundColor Cyan
$JdkPath = Join-Path $ProjectRoot ".tools\jdk-25"
$MavenPath = "D:\maven\apache-maven-3.9.11\bin\mvn.cmd"
$BackendDir = Join-Path $ProjectRoot "ai-tdc-backend"
$FrontendDir = Join-Path $ProjectRoot "ai-tdc-frontend"

if (-not (Test-Path $JdkPath)) {
    throw "JDK 25 not found: $JdkPath"
}
if (-not (Test-Path $MavenPath)) {
    throw "Maven not found: $MavenPath"
}

New-Item -ItemType Directory -Force -Path $LogDir | Out-Null
Clear-LogFile $BackendLog
Clear-LogFile $BackendErrLog
Clear-LogFile $FrontendLog
Clear-LogFile $FrontendErrLog
Clear-LogFile $BackendRunner
Clear-LogFile $FrontendRunner

Write-Host "  JAVA_HOME = $JdkPath" -ForegroundColor Gray
Write-Host "  Maven     = $MavenPath" -ForegroundColor Gray
Write-Host "  Log dir   = $LogDir" -ForegroundColor Gray

$backendRunnerLines = @(
    ". `"$ProjectRoot\env.ps1`" | Out-Null",
    "Set-Location `"$BackendDir`"",
    '# 本地启动直接使用测试环境配置:启动时从 Nacos 拉取 ai-tdc-test.yaml(已上传),不再使用 local profile',
    '# 本地实例同样注册到 test 命名空间(127.0.0.1:8280, group=CENTER_SERVER_GROUP)',
    '$env:NACOS_NAMESPACE = "test"',
    'mvn -q clean package -DskipTests "-Dmaven.compiler.encoding=UTF-8"',
    "if (`$LASTEXITCODE -ne 0) { exit `$LASTEXITCODE }",
    # 用 JAR 运行，避免 IDE 的 JDT 语言服务器污染 target/classes 导致运行时 ClassNotFoundException/TypeNotPresentException
    "java -jar `"target\ai-tdc-backend-0.0.1-SNAPSHOT.jar`""
)
$frontendRunnerLines = @(
    "Set-Location `"$FrontendDir`"",
    "npm run dev"
)

Set-Content -Path $BackendRunner -Value $backendRunnerLines -Encoding UTF8
Set-Content -Path $FrontendRunner -Value $frontendRunnerLines -Encoding UTF8

Write-Host "`n[3/4] Starting backend and frontend..." -ForegroundColor Cyan
$backendProcess = Start-LoggedProcess "powershell.exe" @("-NoProfile", "-ExecutionPolicy", "Bypass", "-File", $BackendRunner) $BackendDir $BackendLog $BackendErrLog

$frontendProcess = Start-LoggedProcess "powershell.exe" @("-NoProfile", "-ExecutionPolicy", "Bypass", "-File", $FrontendRunner) $FrontendDir $FrontendLog $FrontendErrLog

Write-Host "  Backend PID: $($backendProcess.Id)" -ForegroundColor Gray
Write-Host "  Frontend PID: $($frontendProcess.Id)" -ForegroundColor Gray

Write-Host "`n[4/4] Waiting for services..." -ForegroundColor Cyan
$backendReady = Wait-Ready "http://localhost:8280/actuator/health" "backend" $backendProcess 60
$frontendReady = Wait-Ready "http://localhost:5173" "frontend" $frontendProcess 30

Write-Host "`n===== Start Result =====" -ForegroundColor Green
Write-Host "  Backend:   http://localhost:8280" -ForegroundColor White
Write-Host "  Frontend:  http://localhost:5173" -ForegroundColor White
Write-Host "  Health:    http://localhost:8280/actuator/health" -ForegroundColor Gray
Write-Host "  Backend log: $BackendLog" -ForegroundColor Gray
Write-Host "  Backend err: $BackendErrLog" -ForegroundColor Gray
Write-Host "  Frontend log: $FrontendLog" -ForegroundColor Gray
Write-Host "  Frontend err: $FrontendErrLog" -ForegroundColor Gray

if (-not $backendReady -or -not $frontendReady) {
    Write-Host "`nStartup did not complete successfully. Please check the log files first." -ForegroundColor Yellow
    exit 1
}

Write-Host "`nServices are running in the background." -ForegroundColor Green
