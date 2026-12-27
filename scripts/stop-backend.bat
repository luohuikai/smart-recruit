@echo off
chcp 65001 >nul
echo 正在停止后端服务 (8080/8081/8082/8083) ...
for %%p in (8080 8081 8082 8083) do (
  for /f "tokens=5" %%i in ('netstat -ano ^| findstr ":%%p .*LISTENING"') do (
    taskkill /pid %%i /f >nul 2>nul
    echo 已停止端口 %%p 对应进程
  )
)
echo 正在停止 Nacos ...
if exist "D:\nacos-server-2.3.2\bin\shutdown.cmd" (
  call "D:\nacos-server-2.3.2\bin\shutdown.cmd" >nul 2>nul
)
echo 完成。
pause
