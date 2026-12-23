@echo off
:: RTX Remix for Minecraft - Installer wrapper
:: Installs the RTX Remix mod + runtime + Prism profile for the selected loader.
:: Usage:
::   packaging\installer.bat [loader] [mcVersion]
::   Examples:
::     packaging\installer.bat neoforge 26.3
::     packaging\installer.bat fabric 1.21.1
::     packaging\installer.bat forge 26.3
:: Defaults: loader=neoforge, mcVersion=26.3

setlocal enabledelayedexpansion

if "%~1"=="" (
  set LOADER=neoforge
) else (
  set LOADER=%~1
)

if "%~2"=="" (
  set MCVERSION=26.3
) else (
  set MCVERSION=%~2
)

echo Installing RTX Remix for Minecraft %MCVERSION% with loader %LOADER%...
echo.

powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0installer.ps1" -Mode Install -ModLoader %LOADER% -MinecraftVersion %MCVERSION% -Unattended %*

if errorlevel 1 (
  echo.
  echo Installer failed with error code %errorlevel%.
  exit /b %errorlevel%
)

echo.
echo Install complete. Launch with:
echo   tools\rtx.bat launch --minecraft-version %MCVERSION% --loader %LOADER%
exit /b 0
