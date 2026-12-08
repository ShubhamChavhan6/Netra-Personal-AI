@echo off
cd /d "%~dp0"
:: ─────────────────────────────────────────────────────────────
::  NETRA Startup Script — run.bat
::  Sets JAVA_HOME to JDK 24 and launches NETRA with Maven
:: ─────────────────────────────────────────────────────────────
SET JAVA_HOME=C:\Program Files\Java\jdk-24
SET "MVN_CACHED=%USERPROFILE%\.m2\wrapper\dists\apache-maven-3.9.6\0f95e7798d182e3371f3fee6d8202d3a56e6d71dfd3a2402139882ef2fbe7476\bin\mvn.cmd"
IF EXIST "%MVN_CACHED%" (
    SET "PATH=%JAVA_HOME%\bin;%USERPROFILE%\.m2\wrapper\dists\apache-maven-3.9.6\0f95e7798d182e3371f3fee6d8202d3a56e6d71dfd3a2402139882ef2fbe7476\bin;%PATH%"
) ELSE (
    SET "PATH=%JAVA_HOME%\bin;%USERPROFILE%\tools\apache-maven-3.9.6\bin;%PATH%"
)

echo.
echo  ███╗   ██╗███████╗████████╗██████╗  █████╗
echo  ████╗  ██║██╔════╝╚══██╔══╝██╔══██╗██╔══██╗
echo  ██╔██╗ ██║█████╗     ██║   ██████╔╝███████║
echo  ██║╚██╗██║██╔══╝     ██║   ██╔══██╗██╔══██║
echo  ██║ ╚████║███████╗   ██║   ██║  ██║██║  ██║
echo  ╚═╝  ╚═══╝╚══════╝   ╚═╝   ╚═╝  ╚═╝╚═╝  ╚═╝
echo                         नेत्र · Personal AI
echo.

IF "%GEMINI_API_KEY%"=="" (
    echo [NOTICE] GEMINI_API_KEY is not set in environment.
    echo          Make sure it is configured in src/main/resources/application.properties.
) ELSE (
    echo [OK] GEMINI_API_KEY is set.
)

echo [OK] Vosk offline wake-word engine ready (100%% Local, Zero API Key needed).

IF "%GROQ_API_KEY%"=="" (
    echo [INFO] GROQ_API_KEY not set. Voice transcription will require Groq API key.
) ELSE (
    echo [OK] GROQ_API_KEY is set. Whisper transcription enabled.
)

echo.
echo  Starting NETRA on http://localhost:8080
echo  Press Ctrl+C to stop.
echo.

SET MAVEN_OPTS=-Dsun.java2d.d3d=false -Dsun.java2d.noddraw=true
IF EXIST "%MVN_CACHED%" (
    call "%MVN_CACHED%" spring-boot:run
) ELSE (
    call mvnw.cmd spring-boot:run
)
IF ERRORLEVEL 1 pause
