@echo off
setlocal
title Cooper Pay Gateway API Tests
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

echo Running Cooper Pay standalone API tests...
call gradlew.bat test
pause
