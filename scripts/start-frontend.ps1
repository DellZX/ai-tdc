<#
.SYNOPSIS
    AI-TDC 前端 dev server 一键启动脚本 (Windows)
.DESCRIPTION
    1. 回收 5173 端口上的旧进程
    2. 进入 ai-tdc-frontend，node_modules 缺失时先装依赖
    3. 后台启动 vite dev server，日志重定向到 .logs/frontend.log
    前端默认 5173，`/api` 由 vite 代理到后端 8280（见 vite.config.ts）
.NOTES
    后端请用同目录下的 start.ps1 启动（端口 8280）。本脚本不会启动后端。
.USAGE
    pwsh -File .\scripts\start-frontend.ps1
#>

$ErrorActionPreference = "Stop"
# 本脚本位于 ai-tdc\scripts\ 下，项目根目录 = 脚本所在目录的上一级
$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$ProjectRoot = Split-Path -Parent $ScriptDir
$FrontendDir = Join-Path $ProjectRoot "ai-tdc-frontend"
$LogDir = Join-Path $ProjectRoot ".logs"
$FrontendPort = 5173

# 端口占用即杀，避免"旧进程还在，看的是旧代码"
function Stop-PortProcess($port) {
    $connections = Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue
    if (-not $connections) {
        Write-Host "  [OK]   Port $port is free" -ForegroundColor Green
        return
    }

    foreach ($procId in ($connections | Select-Object -ExpandProperty OwningProcess -Unique)) {
        $proc = Get-Process -Id $procId -ErrorAction SilentlyContinue
        if ($proc) {
            Write-Host "  [Kill] Port $port <- PID $procId ($($proc.ProcessName))" -ForegroundColor Yellow
            Stop-Process -Id $procId -Force
        }
    }
}

Write-Host "===== AI-TDC Frontend Start =====" -ForegroundColor Cyan

if (-not (Test-Path $FrontendDir)) {
    throw "Frontend dir not found: $FrontendDir"
}

Write-Host "`n[1/3] Cleaning old process on port $FrontendPort..." -ForegroundColor Cyan
Stop-PortProcess $FrontendPort
Start-Sleep -Seconds 1

Write-Host "`n[2/3] Preparing dependencies..." -ForegroundColor Cyan
New-Item -ItemType Directory -Force -Path $LogDir | Out-Null
if (-not (Test-Path (Join-Path $FrontendDir "node_modules"))) {
    Write-Host "  node_modules missing, running npm install ..." -ForegroundColor Yellow
    Push-Location $FrontendDir
    try { npm install } finally { Pop-Location }
} else {
    Write-Host "  node_modules found, skip install" -ForegroundColor Gray
}

Write-Host "`n[3/3] Starting vite dev server..." -ForegroundColor Cyan
$process = Start-Process `
    -FilePath "cmd.exe" `
    -ArgumentList "/c", "npm run dev" `
    -WorkingDirectory $FrontendDir `
    -RedirectStandardOutput (Join-Path $LogDir "frontend.log") `
    -RedirectStandardError (Join-Path $LogDir "frontend.err.log") `
    -WindowStyle Hidden `
    -PassThru

Write-Host "  Frontend PID: $($process.Id)" -ForegroundColor Gray

# 等 vite 真正监听端口，而不是只看进程是否还活着
$ready = $false
for ($i = 1; $i -le 30; $i++) {
    if ($process.HasExited) {
        Write-Host "  [ERROR] vite exited early, code: $($process.ExitCode)" -ForegroundColor Red
        break
    }
    if (Get-NetTCPConnection -LocalPort $FrontendPort -State Listen -ErrorAction SilentlyContinue) {
        Write-Host "  [OK]   frontend is ready (http://localhost:$FrontendPort)" -ForegroundColor Green
        $ready = $true
        break
    }
    Write-Host "  ...waiting for frontend ($i/30)" -ForegroundColor Gray
    Start-Sleep -Seconds 2
}

Write-Host "`n===== Start Result =====" -ForegroundColor Green
Write-Host "  Frontend:    http://localhost:$FrontendPort" -ForegroundColor White
Write-Host "  Backend API: http://localhost:8280/ai-tdc/ (via /api proxy)" -ForegroundColor Gray
Write-Host "  Log:         $(Join-Path $LogDir 'frontend.log')" -ForegroundColor Gray

if (-not $ready) {
    Write-Host "`nFrontend did not become ready. Please check the log files." -ForegroundColor Yellow
    exit 1
}