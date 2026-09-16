<#
.SYNOPSIS
    重启 ai-tdc 后端并验证 Nacos 注册/ai_td_kb 表（历史脚本）
.DESCRIPTION
    与 start.ps1 的区别：本脚本额外校验 Nacos 注册日志与 ai_td_kb 表错误，用于排障；
    日常启动请优先用 start.ps1。本脚本原放在 .tools\ 下，已统一收进 scripts\。
.USAGE
    pwsh -File .\scripts\restart-aitdc.ps1
#>
$ErrorActionPreference = "Continue"
# 本脚本位于 ai-tdc\scripts\ 下，项目根目录 = 脚本所在目录的上一级
$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$ProjectRoot = Split-Path -Parent $ScriptDir
$BackendPort = 8280
$JdkPath = Join-Path $ProjectRoot ".tools\jdk-25"
$BackendDir = Join-Path $ProjectRoot "ai-tdc-backend"
$LogDir = Join-Path $ProjectRoot ".logs"
$LogFile = Join-Path $LogDir "aitdc-restart.log"

Write-Host "===== 重启 ai-tdc 后端 =====" -ForegroundColor Cyan

# 1. 设置环境
$env:JAVA_HOME = $JdkPath
$env:Path = "$JdkPath\bin;$env:Path"

# 2. 杀掉后端端口进程
Write-Host "`n[1/4] 清理 $BackendPort 端口..." -ForegroundColor Cyan
$conns = Get-NetTCPConnection -LocalPort $BackendPort -State Listen -ErrorAction SilentlyContinue
if ($conns) {
    $oldPid = ($conns | Select-Object -ExpandProperty OwningProcess -Unique)[0]
    Write-Host "  Kill PID $oldPid" -ForegroundColor Yellow
    Stop-Process -Id $oldPid -Force -ErrorAction SilentlyContinue
    Start-Sleep -Seconds 2
} else {
    Write-Host "  端口空闲" -ForegroundColor Green
}

# 3. 启动后端(后台)
Write-Host "`n[2/4] 启动 ai-tdc-backend..." -ForegroundColor Cyan
New-Item -ItemType Directory -Force -Path $LogDir | Out-Null
if (Test-Path $LogFile) { Remove-Item $LogFile -Force }
$MvnCmd = if (Get-Command mvn -ErrorAction SilentlyContinue) { "mvn" } else { ".\mvnw.cmd" }
Write-Host "  Maven: $MvnCmd" -ForegroundColor Gray
Write-Host "  日志: $LogFile" -ForegroundColor Gray

Start-Process -FilePath "cmd.exe" `
    -ArgumentList "/c", "cd /d `"$BackendDir`" && call $MvnCmd spring-boot:run > `"$LogFile`" 2>&1" `
    -WindowStyle Hidden

# 4. 等待启动完成(最多 90 秒)
Write-Host "`n[3/4] 等待启动(最多 90 秒)..." -ForegroundColor Cyan
$ready = $false
for ($i = 1; $i -le 45; $i++) {
    Start-Sleep -Seconds 2
    $port = Get-NetTCPConnection -LocalPort $BackendPort -State Listen -ErrorAction SilentlyContinue
    if ($port) {
        Write-Host "  [OK] 端口 $BackendPort 已监听 ($i*2s)" -ForegroundColor Green
        $ready = $true
        break
    }
    Write-Host "  ...等待 ($i*2s)" -ForegroundColor Gray
}
if (-not $ready) {
    Write-Host "  [WARN] 端口未就绪,继续检查日志..." -ForegroundColor Yellow
}

# 5. 检查日志关键字
Write-Host "`n[4/4] 检查启动日志..." -ForegroundColor Cyan
Start-Sleep -Seconds 5
if (Test-Path $LogFile) {
    $log = Get-Content $LogFile -Raw -ErrorAction SilentlyContinue
    if ($log -match "NamingService 初始化完成") {
        Write-Host "  [OK] NamingService 初始化完成" -ForegroundColor Green
    } else {
        Write-Host "  [FAIL] 未找到 NamingService 初始化日志" -ForegroundColor Red
    }
    if ($log -match "已注册服务 ai-tdc") {
        Write-Host "  [OK] 已注册到 Nacos" -ForegroundColor Green
    } else {
        Write-Host "  [FAIL] 未找到 Nacos 注册日志" -ForegroundColor Red
    }
    if ($log -match "ai_td_kb.*does not exist") {
        Write-Host "  [FAIL] 仍有 ai_td_kb 表不存在错误" -ForegroundColor Red
    } else {
        Write-Host "  [OK] 未发现 ai_td_kb 表错误" -ForegroundColor Green
    }
    if ($log -match "ERROR.*ai_td_kb") {
        Write-Host "  [FAIL] 发现 ai_td_kb ERROR" -ForegroundColor Red
    }
    # 输出最后 30 行日志
    Write-Host "`n--- 日志最后 30 行 ---" -ForegroundColor DarkGray
    Get-Content $LogFile -Tail 30 | ForEach-Object { Write-Host "  $_" -ForegroundColor DarkGray }
}

# 6. 查询 Nacos 实例
Write-Host "`n===== 查询 Nacos 实例 =====" -ForegroundColor Cyan
try {
    $resp = curl.exe -s "http://nacos-web.taihe.com:80/nacos/v1/ns/instance/list?serviceName=ai-tdc&namespaceId=dev"
    Write-Host "  ai-tdc: $resp" -ForegroundColor Gray
    if ($resp -match '"hosts":\[\]') {
        Write-Host "  [WARN] Nacos 暂无 ai-tdc 实例(心跳未上报)" -ForegroundColor Yellow
    } elseif ($resp -match '127.0.0.1') {
        Write-Host "  [OK] Nacos 已有 ai-tdc 实例" -ForegroundColor Green
    }
} catch {
    Write-Host "  [WARN] Nacos 查询失败: $_" -ForegroundColor Yellow
}

Write-Host "`n===== 完成 =====" -ForegroundColor Green
