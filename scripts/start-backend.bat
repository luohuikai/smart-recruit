@echo off
chcp 65001 >nul
set "BASE=%~dp0.."

echo [1/5] 启动 Nacos (standalone) ...
start "nacos" cmd /c "cd /d D:\nacos-server-2.3.2\bin && startup.cmd -m standalone"
echo      等待 Nacos 就绪 (约 15 秒) ...
timeout /t 15 /nobreak >nul

echo [2/5] 启动 user-service (8081) ...
start "user-service" /d "%BASE%\backend\user-service" cmd /k "java -Xms64m -Xmx288m -XX:MaxMetaspaceSize=128m -XX:+UseSerialGC -jar target\user-service-1.0.0.jar"
echo [3/5] 启动 biz-service (8082) ...
start "biz-service" /d "%BASE%\backend\biz-service" cmd /k "java -Xms64m -Xmx288m -XX:MaxMetaspaceSize=128m -XX:+UseSerialGC -jar target\biz-service-1.0.0.jar"
echo [4/5] 启动 agent-service (8083) ...
start "agent-service" /d "%BASE%\backend\agent-service" cmd /k "java -Xms64m -Xmx288m -XX:MaxMetaspaceSize=128m -XX:+UseSerialGC -jar target\agent-service-1.0.0.jar"
echo [5/5] 启动 gateway (8080) ...
start "gateway" /d "%BASE%\backend\gateway" cmd /k "java -Xms64m -Xmx288m -XX:MaxMetaspaceSize=128m -XX:+UseSerialGC -jar target\gateway-1.0.0.jar"

echo.
echo 全部服务启动中，约 30 秒后可访问: http://127.0.0.1:8080/api
echo 提示: 首次运行前请先执行 sql/schema.sql 与 sql/data.sql，并确保 MySQL、Redis 已启动
pause
