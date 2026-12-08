@echo off
chcp 65001 >nul
title 手表/手机 陀螺仪鼠标接收端
echo 正在尝试放行 Windows 防火墙 UDP 25800 端口（如无管理员权限将自动跳过）...
netsh advfirewall firewall show rule name="WatchGyroMouseUDP" >nul 2>&1
if errorlevel 1 (
    netsh advfirewall firewall add rule name="WatchGyroMouseUDP" dir=in action=allow protocol=UDP localport=25800 >nul 2>&1
)
python "%~dp0WatchMouseReceiver.py"
pause
