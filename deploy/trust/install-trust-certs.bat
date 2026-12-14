@echo off
setlocal EnableExtensions

net session >nul 2>&1
if errorlevel 1 (
    echo [ERROR] Administrator privileges are required. Right-click and choose "Run as administrator".
    exit /b 1
)

set "SCRIPT_DIR=%~dp0"
if "%SCRIPT_DIR:~-1%"=="\" set "SCRIPT_DIR=%SCRIPT_DIR:~0,-1%"

set "ROOT_CERT="
if exist "%SCRIPT_DIR%\Zafta-QMS-Root-CA.crt" set "ROOT_CERT=%SCRIPT_DIR%\Zafta-QMS-Root-CA.crt"
if not defined ROOT_CERT if exist "%SCRIPT_DIR%\certs\shared\root.crt" set "ROOT_CERT=%SCRIPT_DIR%\certs\shared\root.crt"
if not defined ROOT_CERT if exist "%SCRIPT_DIR%\root.crt" set "ROOT_CERT=%SCRIPT_DIR%\root.crt"

if not defined ROOT_CERT (
    echo [ERROR] Missing Zafta-QMS-Root-CA.crt in "%SCRIPT_DIR%".
    exit /b 1
)

set "INT_CERT="
if exist "%SCRIPT_DIR%\Zafta-QMS-Intermediate-CA.crt" set "INT_CERT=%SCRIPT_DIR%\Zafta-QMS-Intermediate-CA.crt"
if not defined INT_CERT if exist "%SCRIPT_DIR%\certs\shared\intermediate.crt" set "INT_CERT=%SCRIPT_DIR%\certs\shared\intermediate.crt"
if not defined INT_CERT if exist "%SCRIPT_DIR%\intermediate.crt" set "INT_CERT=%SCRIPT_DIR%\intermediate.crt"

set "CS_CERT="
if exist "%SCRIPT_DIR%\Zafta-QMS-CodeSigning.cer" set "CS_CERT=%SCRIPT_DIR%\Zafta-QMS-CodeSigning.cer"
if not defined CS_CERT if exist "%SCRIPT_DIR%\certs\shared\codesign.cer" set "CS_CERT=%SCRIPT_DIR%\certs\shared\codesign.cer"
if not defined CS_CERT if exist "%SCRIPT_DIR%\codesign.cer" set "CS_CERT=%SCRIPT_DIR%\codesign.cer"

echo [1/3] Installing Zafta QMS Root CA into LocalMachine\Root...
certutil.exe -addstore -f "Root" "%ROOT_CERT%"
if errorlevel 1 (
    echo [ERROR] Failed to install Root CA certificate.
    exit /b 1
)

if defined INT_CERT (
    echo [2/3] Installing Zafta QMS Intermediate CA into LocalMachine\CA...
    certutil.exe -addstore -f "CA" "%INT_CERT%"
    if errorlevel 1 (
        echo [ERROR] Failed to install Intermediate CA certificate.
        exit /b 1
    )
) else (
    echo [2/3] Intermediate CA certificate not found; skipped.
)

if defined CS_CERT (
    echo [3/3] Installing Zafta QMS Code Signing certificate into LocalMachine\TrustedPublisher...
    certutil.exe -addstore -f "TrustedPublisher" "%CS_CERT%"
    if errorlevel 1 (
        echo [ERROR] Failed to install Code Signing certificate.
        exit /b 1
    )
) else (
    echo [3/3] Code Signing certificate not found; skipped.
)

echo.
echo [SUCCESS] Zafta QMS trust certificates installed successfully.
exit /b 0
