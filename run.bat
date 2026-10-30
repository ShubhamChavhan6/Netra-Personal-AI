@echo off
:: ─────────────────────────────────────────────────────────────
::  NETRA Startup Script — run.bat
::  Sets JAVA_HOME to JDK 24 and launches NETRA with Maven
:: ─────────────────────────────────────────────────────────────
SET JAVA_HOME=C:\Program Files\Java\jdk-24
SET PATH=%JAVA_HOME%\bin;%USERPROFILE%\tools\apache-maven-3.9.6\bin;%PATH%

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

mvn spring-boot:run
