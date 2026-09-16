# ai-tdc 脚本目录说明

本目录收纳 `ai-tdc` 的全部启动 / 重启 / 评测脚本。所有脚本都已改为**相对自身位置推导项目根目录**（==本目录的上一级），因此可以直接从任意工作目录调用。

> 约定：命令示例均以项目根目录 `ai-tdc\` 为当前目录。

## 一、脚本清单

| 脚本 | 适用系统 | 用途 | 用法 |
|------|---------|------|------|
| [env.ps1](env.ps1) | Windows | **环境隔离**（不改系统全局配置）：把 `JAVA_HOME` 指向 `.tools\jdk-25`（缺失则回退 `.tools\jdk-21` → `D:\jdk17`），并前置 Maven `D:\maven\apache-maven-3.9.11` 到 `PATH` | `. .\scripts\env.ps1`（**必须 dot-source**，否则只在子进程生效） |
| [start.ps1](start.ps1) | Windows | **后端一键启动**：清 8280 端口 → 生成后台运行器 → `mvn clean package -DskipTests` → `java -jar` 启动 → 轮询 `/actuator/health` 判活 | `pwsh -File .\scripts\start.ps1` |
| [start-frontend.ps1](start-frontend.ps1) | Windows | **前端一键启动**：清 5173 端口 → 缺 `node_modules` 时 `npm install` → 后台 `npm run dev`（vite）→ 轮询端口判活 | `pwsh -File .\scripts\start-frontend.ps1` |
| [run-eval.ps1](run-eval.ps1) | Windows | **离线/在线评测**：锁定 JDK 25 + Maven → 打包 → `java -jar ... eval` 显式走 CLI 模式 | `pwsh -File .\scripts\run-eval.ps1 -Suite chat-smoke -Limit 5 -Offline` |
| [restart-aitdc.ps1](restart-aitdc.ps1) | Windows | **历史排障脚本**：重启后端并额外校验 Nacos 注册日志、`ai_td_kb` 表错误，最后查一次 Nacos 实例列表 | `pwsh -File .\scripts\restart-aitdc.ps1` |
| [start-local.sh](start-local.sh) | Linux / macOS | **整套本地环境**（后端 + 前端 + PostgreSQL + Redis + MariaDB）启停与状态查询 | `./scripts/start-local.sh [start\|stop\|restart\|status\|logs]` |

## 二、Windows 典型用法

```powershell
# 1. 只启动后端（配置从 Nacos test 命名空间拉取，端口 8280）
pwsh -File .\scripts\start.ps1

# 2. 只启动前端（端口 5173，/api 由 vite 代理到 8280）
pwsh -File .\scripts\start-frontend.ps1

# 3. 直接编译调试时，先隔离环境再手动敲命令
. .\scripts\env.ps1
cd .\ai-tdc-backend
mvn clean package -DskipTests
java -jar target\ai-tdc-backend-0.0.1-SNAPSHOT.jar

# 4. 跑评测
pwsh -File .\scripts\run-eval.ps1 -Suite golden -Limit 5 -Offline
```

## 三、需要注意的点

1. **`env.ps1` 必须用 `.`（dot-source）加载**；用 `.\scripts\env.ps1` 直接执行只会影响那个子进程，当前窗口环境不变。
2. **端口约定**：后端 `8280`，前端 `5173`（`start-local.sh` 在 Linux 下用 `5174`，并额外代理 `18080`）。历史脚本 `restart-aitdc.ps1` 里的 `8180` 已按现行配置统一为 `8280`。
3. **日志位置**：Windows 脚本统一写 `.logs\`（`backend.log` / `backend.err.log` / `frontend.log` / `aitdc-restart.log`）；Linux 脚本写 `.local/logs/`。`start.ps1` 还会在 `.logs\start-backend.ps1` 生成一个运行时后台运行器（每次启动自动覆盖，无需手工编辑）。
4. **`start.ps1` 与 `restart-aitdc.ps1` 的区别**：前者是日常启动（快、只管拉起并判活）；后者附带 Nacos 注册与 `ai_td_kb` 表校验，适合排障。日常请用 `start.ps1`。
5. **评测报告落盘位置**：`eval` 的报告目录 `evals/reports` 是相对进程工作目录的，因此 `run-eval.ps1` 会 `Push-Location` 到 `ai-tdc-backend` 再执行；手工敲 `java -jar` 时请在 `ai-tdc-backend` 目录下执行。
6. **依赖的绝对路径**：JDK 为 `.tools\jdk-25`（随仓库本地工具目录，`.gitignore` 已忽略），Maven 为 `D:\maven\apache-maven-3.9.11`。换机器需要同步调整这两处。