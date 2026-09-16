#!/bin/bash
# ai-tdc 本地环境一键启停脚本 (环境隔离)
# 用法: ./scripts/start-local.sh [start|stop|status|restart|logs]
set -e
# 本脚本位于 ai-tdc/scripts/ 下，项目根目录 = 脚本所在目录的上一级
SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
PROJ_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
LOCAL_DIR="$PROJ_DIR/.local"
BACKEND_DIR="$PROJ_DIR/ai-tdc-backend"
FRONTEND_DIR="$PROJ_DIR/ai-tdc-frontend"
BACKEND_PORT=8280
FRONTEND_PORT=5174
PG_PORT=15432
REDIS_PORT=16379
MYSQL_PORT=13306

BACKEND_LOG="$LOCAL_DIR/logs/backend.log"
FRONTEND_LOG="$LOCAL_DIR/logs/frontend.log"

start_pg() {
    if pg_isready -h 127.0.0.1 -p $PG_PORT -q 2>/dev/null; then
        echo "[PG] PostgreSQL 已在 $PG_PORT 运行"
    else
        echo "[PG] 启动 PostgreSQL on port $PG_PORT ..."
        pg_ctlcluster 16 aitdc start 2>&1 | tail -3
    fi
}
start_redis() {
    if ss -tln | grep -q ":$REDIS_PORT "; then
        echo "[Redis] Redis 已在 $REDIS_PORT 运行"
    else
        echo "[Redis] 启动 Redis on port $REDIS_PORT ..."
        redis-server "$LOCAL_DIR/redis.conf"
    fi
}
start_mysql() {
    if ss -tln | grep -q ":$MYSQL_PORT "; then
        echo "[MySQL] MariaDB 已在 $MYSQL_PORT 运行"
    else
        echo "[MySQL] 启动 MariaDB on port $MYSQL_PORT ..."
        mysqld --defaults-file="$LOCAL_DIR/my.cnf" --user=root &
        sleep 3
    fi
}
start_backend() {
    if ss -tln | grep -q ":$BACKEND_PORT "; then
        echo "[Backend] 后端已在 $BACKEND_PORT 运行"
    else
        echo "[Backend] 构建并启动后端 (profile=local, port=$BACKEND_PORT) ..."
        cd "$BACKEND_DIR"
        mvn package -DskipTests -q 2>&1 | tail -5
        nohup java -Dhttps.proxyHost=127.0.0.1 -Dhttps.proxyPort=18080 \
             -Dhttp.proxyHost=127.0.0.1 -Dhttp.proxyPort=18080 \
             -Dhttp.nonProxyHosts="localhost|127.0.0.1|10.*|192.168.*" \
             -jar target/ai-tdc-backend-0.0.1-SNAPSHOT.jar \
             --spring.profiles.active=local > "$BACKEND_LOG" 2>&1 &
        echo "[Backend] 启动中(PID=$!)，请等待约 10s ..."
    fi
}
start_frontend() {
    if ss -tln | grep -q ":$FRONTEND_PORT "; then
        echo "[Frontend] 前端已在 $FRONTEND_PORT 运行"
    else
        echo "[Frontend] 启动前端 dev server (port=$FRONTEND_PORT) ..."
        cd "$FRONTEND_DIR"
        if [ ! -d node_modules ]; then
            echo "[Frontend] node_modules 不存在，先安装依赖 ..."
            npm install --legacy-peer-deps
        fi
        nohup npx vite --config vite.config.local.ts --host 0.0.0.0 > "$FRONTEND_LOG" 2>&1 &
        echo "[Frontend] 启动中(PID=$!)..."
    fi
}
stop_all() {
    echo "[Stop] 停止前后端 ..."
    pkill -f "ai-tdc-backend-0.0.1-SNAPSHOT.jar" 2>/dev/null && echo "  - 后端已停" || echo "  - 后端未运行"
    pkill -f "vite.*vite.config.local" 2>/dev/null && echo "  - 前端已停" || echo "  - 前端未运行"
}
status() {
    echo "================= ai-tdc 本地环境状态 ================="
    echo ""
    echo "服务           端口      状态"
    echo "-------------  --------  ------------------------------"
    pg_isready -h 127.0.0.1 -p $PG_PORT -q 2>/dev/null \
        && printf "%-13s  %-8s  \033[32m运行中\033[0m\n" "PostgreSQL" "$PG_PORT" \
        || printf "%-13s  %-8s  \033[31m已停止\033[0m\n" "PostgreSQL" "$PG_PORT"
    ss -tln | grep -q ":$REDIS_PORT " \
        && printf "%-13s  %-8s  \033[32m运行中\033[0m\n" "Redis" "$REDIS_PORT" \
        || printf "%-13s  %-8s  \033[31m已停止\033[0m\n" "Redis" "$REDIS_PORT"
    ss -tln | grep -q ":$MYSQL_PORT " \
        && printf "%-13s  %-8s  \033[32m运行中\033[0m\n" "MariaDB" "$MYSQL_PORT" \
        || printf "%-13s  %-8s  \033[31m已停止\033[0m\n" "MariaDB" "$MYSQL_PORT"
    ss -tln | grep -q ":$BACKEND_PORT " \
        && printf "%-13s  %-8s  \033[32m运行中\033[0m\n" "Backend" "$BACKEND_PORT" \
        || printf "%-13s  %-8s  \033[31m已停止\033[0m\n" "Backend" "$BACKEND_PORT"
    ss -tln | grep -q ":$FRONTEND_PORT " \
        && printf "%-13s  %-8s  \033[32m运行中\033[0m\n" "Frontend" "$FRONTEND_PORT" \
        || printf "%-13s  %-8s  \033[31m已停止\033[0m\n" "Frontend" "$FRONTEND_PORT"
    echo ""
    echo "预览地址: http://localhost:$FRONTEND_PORT/"
    echo "后端 API: http://localhost:$BACKEND_PORT/ai-tdc/"
    echo ""
    echo "默认登录: 邮箱 fanzongxuan (自动补全 @taihe.com)  密码 REDACTED_LOCAL_PASSWORD"
    echo "================= 日志位置: .local/logs/ ================="
}

case "${1:-start}" in
    start)
        mkdir -p "$LOCAL_DIR/logs" "$LOCAL_DIR/run"
        start_pg; start_redis; start_mysql
        sleep 1
        start_backend
        sleep 5
        start_frontend
        sleep 3
        echo ""
        status
        ;;
    stop)
        stop_all
        ;;
    restart)
        stop_all
        sleep 2
        "$0" start
        ;;
    status)
        status
        ;;
    logs)
        if [ "$2" = "backend" ]; then
            tail -f "$BACKEND_LOG"
        elif [ "$2" = "frontend" ]; then
            tail -f "$FRONTEND_LOG"
        else
            echo "用法: $0 logs [backend|frontend]"
        fi
        ;;
    *)
        echo "用法: $0 [start|stop|restart|status|logs]"
        exit 1
        ;;
esac
