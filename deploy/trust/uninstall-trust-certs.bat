@echo off
setlocal EnableExtensions

net session >nul 2>&1
if errorlevel 1 (
    echo [ERROR] Administrator privileges are required. Right-click and choose "Run as administrator".
    exit /b 1
)

echo [1/3] Removing Zafta QMS Code Signing from LocalMachine\TrustedPublisher...
certutil.exe -store "TrustedPublisher" "Zafta QMS Code Signing" >nul 2>&1
if not errorlevel 1 (
    certutil.exe -delstore "TrustedPublisher" "Zafta QMS Code Signing"
    if errorlevel 1 (
        echo [ERROR] Failed to remove Zafta QMS Code Signing certificate.
        exit /b 1
    )
) else (
    echo Not present in TrustedPublisher.
)

echo [2/3] Removing Zafta QMS Intermediate CA from LocalMachine\CA...
certutil.exe -store "CA" "Zafta QMS Intermediate CA" >nul 2>&1
if not errorlevel 1 (
    certutil.exe -delstore "CA" "Zafta QMS Intermediate CA"
    if errorlevel 1 (
        echo [ERROR] Failed to remove Zafta QMS Intermediate CA certificate.
        exit /b 1
    )
) else (
    echo Not present in CA.
)

echo [3/3] Removing Zafta QMS Root CA from LocalMachine\Root...
certutil.exe -store "Root" "Zafta QMS Root CA" >nul 2>&1
if not errorlevel 1 (
    certutil.exe -delstore "Root" "Zafta QMS Root CA"
    if errorlevel 1 (
        echo [ERROR] Failed to remove Zafta QMS Root CA certificate.
        exit /b 1
    )
) else (
    echo Not present in Root.
)

echo.
echo [SUCCESS] Zafta QMS trust certificates cleanup completed.
exit /b 0
