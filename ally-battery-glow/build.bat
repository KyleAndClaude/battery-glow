@echo off
rem Builds AllyBatteryGlow.exe with the C# compiler included in Windows.
cd /d "%~dp0"
"%WINDIR%\Microsoft.NET\Framework64\v4.0.30319\csc.exe" /nologo /optimize /target:winexe /out:AllyBatteryGlow.exe /r:System.dll,System.Drawing.dll,System.Windows.Forms.dll AllyBatteryGlow.cs
if errorlevel 1 (
  echo.
  echo Build failed. If AllyBatteryGlow is running, quit it from the tray and try again.
  pause
  exit /b 1
)
echo Built AllyBatteryGlow.exe - starting it now. Look for the ring in the system tray.
start "" AllyBatteryGlow.exe
timeout /t 5 >nul
