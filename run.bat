@echo off
chcp 65001 >nul
cd /d "%~dp0"
setlocal EnableExtensions

where java >nul 2>nul
IF ERRORLEVEL 1 (
    echo [ERROR] Java 21+ was not found on PATH.
    echo         Please install Java 21+ or set JAVA_HOME, or use the packaged Windows build.
    pause
    exit /b 1
)

IF EXIST ".env" (
    for /f "usebackq eol=# tokens=1,* delims==" %%A in (".env") do (
        if not "%%~A"=="" set "%%~A=%%~B"
    )
)

echo.
echo   _   _ _____ _____ ____      _
echo  ^| \ ^| ^| ____^|_   _^|  _ \    / \
echo  ^|  \^| ^|  _^|   ^| ^| ^| ^|_) ^|  / _ \
echo  ^| ^|\  ^| ^|___  ^| ^| ^|  _ ^<  / ___ \
echo  ^|_^| \_^|_____^| ^|_^| ^|_^| \_\/_/   \_\
echo            NETRA - Personal AI
echo.

IF "%GEMINI_API_KEY%"=="" (
    echo [INFO] GEMINI_API_KEY not set. Starting in offline fallback mode.
) ELSE (
    echo [OK] GEMINI_API_KEY is configured.
)

IF "%GROQ_API_KEY%"=="" (
    echo [INFO] GROQ_API_KEY not set. Voice STT will require a Groq key when used.
) ELSE (
    echo [OK] GROQ_API_KEY is configured. Whisper transcription enabled.
)

echo [OK] Vosk wake-word model auto-loads (or downloads on first launch).
echo.
echo  Starting NETRA (default http://localhost:8080, auto-falls back if busy)
echo  Press Ctrl+C to stop.
echo.

SET "MAVEN_OPTS=-Dsun.java2d.d3d=false -Dsun.java2d.noddraw=true"
call .\mvnw.cmd spring-boot:run
IF ERRORLEVEL 1 pause
