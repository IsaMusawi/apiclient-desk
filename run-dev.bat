@echo off
setlocal EnableExtensions
cd /d "%~dp0"

REM --- Isolasi environment agar tidak mewarisi setting global Java 7 ---
set "JAVA_TOOL_OPTIONS="
set "_JAVA_OPTIONS="

if not exist "target\app.jar" (
    echo [ERROR] target\app.jar belum ditemukan. Jalankan build.bat terlebih dahulu.
    pause
    exit /b 1
)

if not exist "target\jre\bin\java.exe" (
    echo [ERROR] target\jre\bin\java.exe belum ditemukan. Jalankan build.bat terlebih dahulu.
    pause
    exit /b 1
)

set "JVM_OPTS=-Xms128m -Xmx2g -XX:+UseZGC -XX:+ZGenerational -Dfile.encoding=UTF-8"

echo === Menjalankan APIClient (Mode Dev / Debug Console) ===
"target\jre\bin\java.exe" %JVM_OPTS% -jar "target\app.jar"
set "APP_EXIT=%ERRORLEVEL%"

if %APP_EXIT% neq 0 (
    echo.
    echo [ERROR] Aplikasi berhenti dengan exit code %APP_EXIT%.
    pause
)

endlocal & exit /b %APP_EXIT%