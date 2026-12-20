@echo off
setlocal
title Cooper Pay Gateway API Server
cd /d "%~dp0"

if not defined JAVA_HOME (
    if exist "%USERPROFILE%\.jdks\temurin-25.0.5.1\bin\java.exe" (
        set "JAVA_HOME=%USERPROFILE%\.jdks\temurin-25.0.5.1"
    ) else if exist "C:\Program Files\Android\Android Studio1\jbr\bin\java.exe" (
        set "JAVA_HOME=C:\Program Files\Android\Android Studio1\jbr"
    ) else if exist "C:\Program Files\Android\Android Studio\jbr\bin\java.exe" (
        set "JAVA_HOME=C:\Program Files\Android\Android Studio\jbr"
    )
)

echo Using JAVA_HOME=%JAVA_HOME%
echo Starting Cooper Pay Payment Gateway API on http://localhost:8080 ...
echo   Dashboard:  http://localhost:8080/dashboard
echo   Swagger UI: http://localhost:8080/docs
echo   Health:     http://localhost:8080/health
echo.
start "" /b powershell -NoProfile -WindowStyle Hidden -Command "for($i=0;$i -lt 60;$i++){try{if((Invoke-WebRequest 'http://127.0.0.1:8080/health' -TimeoutSec 1 -UseBasicParsing).StatusCode -eq 200){Start-Process 'http://localhost:8080/dashboard';break}}catch{};Start-Sleep -Seconds 1}"
call gradlew.bat :gateway-api:run
pause
