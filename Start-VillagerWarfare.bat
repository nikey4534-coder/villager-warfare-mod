@echo off
chcp 65001 >nul
setlocal
title 村民重装军武 (Villager Warfare) - 启动器

cd /d "%~dp0"

if not defined JAVA_HOME (
    if exist "%LOCALAPPDATA%\Programs\Microsoft\jdk-21.0.9.10-hotspot\bin\java.exe" (
        set "JAVA_HOME=%LOCALAPPDATA%\Programs\Microsoft\jdk-21.0.9.10-hotspot"
    )
)

echo ============================================================
echo   村民重装军武 (Villager Warfare) - Minecraft 1.21.1 NeoForge
echo ============================================================
echo.
echo   正在编译并启动中文测试客户端，请稍候约 10~20 秒...
echo   (关闭游戏窗口后本窗口会自动退出，不会残留后台服务)
echo.

call "%~dp0gradlew.bat" runClient --no-daemon
set "EXIT_CODE=%ERRORLEVEL%"

if not "%EXIT_CODE%"=="0" (
    echo.
    echo [错误] 游戏启动或运行异常退出，错误码: %EXIT_CODE%
    echo 请查看上方日志或 run\logs\latest.log
    pause
)

endlocal & exit /b %EXIT_CODE%
