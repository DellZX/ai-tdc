<#
.SYNOPSIS
    AI-TDC 一键启动脚本
.DESCRIPTION
    1. Kill 占用端口 8180 (后端) 和 5173 (前端) 的旧进程
    2. 使用 JDK 25 启动后端 (Spring Boot)
    3. 启动前端 (Vite dev server)
    4. 等待就绪后输出访问地址
#>

$ErrorActionPreference = "Stop"
$ProjectRoot = Split-Path -Parent $MyInvocation.MyCommand.Path

Write-Host "===== AI-TDC 一键启动 =====" -ForegroundColor Cyan

# --- 1. Kill 旧进程 ---
function Stop-PortProcess($port) {
    $connections = Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue
    if ($connections) {
        $pids = $connections | Select-Object -ExpandProperty OwningProcess -Unique
        foreach ($procId in $pids) {
            $proc = Get-Process -Id $procId -ErrorAction SilentlyContinue
            if ($proc) {
                Write-Host "  [Kill] 端口 $port <- PID $procId ($($proc.ProcessName))" -ForegroundColor Yellow
                Stop-Process -Id $procId -Force
            }
        }
    } else {
        Write-Host "  [OK]   端口 $port 空闲" -ForegroundColor Green
    }
}

Write-Host "`n[1/4] 清理旧进程..." -ForegroundColor Cyan
Stop-PortProcess 8180
Stop-PortProcess 5173
Start-Sleep -Seconds 1

# 注:PostgreSQL/Redis/MySQL 均使用云服务器(42.192.210.146 / 10.16.10.82),无需本地启动
# 配置见 application.yml,默认连接云数据库

# --- 2. 启动后端 ---
Write-Host "`n[2/4] 启动后端 (JDK 25 + Spring Boot)..." -ForegroundColor Cyan

$JdkPath = Join-Path $ProjectRoot ".tools\jdk-25"
if (-not (Test-Path $JdkPath)) {
    Write-Host "  [ERROR] JDK 25 不存在: $JdkPath" -ForegroundColor Red
    exit 1
}

$env:JAVA_HOME = $JdkPath
$env:Path = "$JdkPath\bin;$env:Path"

Write-Host "  JAVA_HOME = $JdkPath" -ForegroundColor Gray
$BackendDir = Join-Path $ProjectRoot "ai-tdc-backend"

# 优先使用系统 Maven (D:\maven)，回退到 mvnw.cmd
$MvnCmd = if (Get-Command mvn -ErrorAction SilentlyContinue) { "mvn" } else { ".\mvnw.cmd" }
Write-Host "  Maven: $MvnCmd" -ForegroundColor Gray

$BackendJob = Start-Job -ScriptBlock {
    param($dir, $javaHome, $mvnCmd)
    $env:JAVA_HOME = $javaHome
    $env:Path = "$javaHome\bin;$env:Path"
    Set-Location $dir
    Invoke-Expression "$mvnCmd spring-boot:run -Dspring-boot.run.profiles=local 2>&1"
} -ArgumentList $BackendDir, $JdkPath, $MvnCmd

Write-Host "  后端 Job ID: $($BackendJob.Id)" -ForegroundColor Gray

# --- 3. 启动前端 ---
Write-Host "`n[3/4] 启动前端 (Vite)..." -ForegroundColor Cyan

$FrontendDir = Join-Path $ProjectRoot "ai-tdc-frontend"
$FrontendJob = Start-Job -ScriptBlock {
    param($dir)
    Set-Location $dir
    npm run dev 2>&1
} -ArgumentList $FrontendDir

Write-Host "  前端 Job ID: $($FrontendJob.Id)" -ForegroundColor Gray

# --- 4. 等待就绪 ---
Write-Host "`n[4/4] 等待服务就绪..." -ForegroundColor Cyan

function Wait-Ready($url, $name, $maxRetries = 60) {
    for ($i = 1; $i -le $maxRetries; $i++) {
        try {
            $response = Invoke-WebRequest -Uri $url -UseBasicParsing -TimeoutSec 3 -ErrorAction Stop
            if ($response.StatusCode -lt 500) {
                Write-Host "  [OK]   $name 就绪 ($url)" -ForegroundColor Green
                return $true
            }
        } catch {
            # 继续等待
        }
        Write-Host "  ...等待 $name ($i/$maxRetries)" -ForegroundColor Gray
        Start-Sleep -Seconds 2
    }
    Write-Host "  [WARN] $name 超时，请检查日志" -ForegroundColor Yellow
    return $false
}

Wait-Ready "http://localhost:8180/actuator/health" "后端" 60
Wait-Ready "http://localhost:5173" "前端" 30

Write-Host "`n===== 启动完成 =====" -ForegroundColor Green
Write-Host "  前端:   http://localhost:5173" -ForegroundColor White
Write-Host "  后端:   http://localhost:8180" -ForegroundColor White
Write-Host "  健康检查: http://localhost:8180/actuator/health" -ForegroundColor Gray
Write-Host ""
Write-Host "  按 Ctrl+C 停止所有服务" -ForegroundColor Gray
Write-Host ""

# 持续输出后端日志
try {
    while ($true) {
        Receive-Job $BackendJob -ErrorAction SilentlyContinue | ForEach-Object { Write-Host "  [Backend] $_" -ForegroundColor DarkGray }
        Receive-Job $FrontendJob -ErrorAction SilentlyContinue | ForEach-Object { Write-Host "  [Frontend] $_" -ForegroundColor DarkGray }
        Start-Sleep -Milliseconds 500
    }
} finally {
    Write-Host "`n停止服务..." -ForegroundColor Yellow
    Stop-Job $BackendJob -ErrorAction SilentlyContinue
    Stop-Job $FrontendJob -ErrorAction SilentlyContinue
    Remove-Job $BackendJob -ErrorAction SilentlyContinue
    Remove-Job $FrontendJob -ErrorAction SilentlyContinue
}
