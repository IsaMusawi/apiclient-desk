@echo off
setlocal EnableExtensions

set "JAVA_HOME=C:\Users\muhammada27\Documents\SM_TOOLS\java\jdk-21"
set "MAVEN_HOME=C:\Users\muhammada27\Documents\SM_TOOLS\apache-maven-3.9.11"
set "M2_HOME=%MAVEN_HOME%"
set "MAVEN_OPTS="
set "JAVA_TOOL_OPTIONS="
set "_JAVA_OPTIONS="
set "PATH=%JAVA_HOME%\bin;%MAVEN_HOME%\bin;%PATH%"

if not exist "%JAVA_HOME%\bin\javac.exe" (
    echo [ERROR] javac.exe tidak ditemukan di "%JAVA_HOME%\bin\".
    echo Pastikan folder jdk-21 langsung berisi subfolder bin\ dan jmods\.
    exit /b 1
)

if not exist "%JAVA_HOME%\bin\jlink.exe" (
    echo [ERROR] jlink.exe tidak ditemukan di "%JAVA_HOME%\bin\".
    echo Pastikan folder tersebut berisi JDK 21 lengkap, bukan JRE.
    exit /b 1
)

if not exist "%MAVEN_HOME%\bin\mvn.cmd" (
    echo [ERROR] mvn.cmd tidak ditemukan di "%MAVEN_HOME%\bin\".
    echo Pastikan folder apache-maven-3.9.11 langsung berisi subfolder bin\.
    exit /b 1
)

set "MVN_CMD=%MAVEN_HOME%\bin\mvn.cmd"

echo === Verifikasi Java dan Maven ===
call "%MVN_CMD%" -v
if errorlevel 1 (
    echo [ERROR] Gagal menjalankan Maven.
    exit /b 1
)

echo.
echo === Build app.jar + custom JRE + ZIP ===
REM Opsional: aktifkan baris ini (dan beri REM pada baris di bawahnya)
REM jika ~/.m2/settings.xml proyek Java 7 memakai mirror/proxy internal:
REM call "%MVN_CMD%" -s "%~dp0scripts\settings-public.xml" "-Dmaven.repo.local=%~dp0.m2-repo" clean package

call "%MVN_CMD%" clean package
set "BUILD_EXIT=%ERRORLEVEL%"

echo.
if %BUILD_EXIT% equ 0 (
    echo [OK] Build selesai. File ZIP siap di folder target\.
) else (
    echo [ERROR] Build gagal, exit code: %BUILD_EXIT%.
)

endlocal & exit /b %BUILD_EXIT%