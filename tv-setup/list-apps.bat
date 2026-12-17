@echo off
REM Saves every app on the TV to tv-apps.txt, so you can send it to Claude for the bloatware cleanup.
if "%1"=="" (echo Usage: list-apps.bat 192.168.1.50 & exit /b 1)
adb connect %1:5555
timeout /t 2 >nul
adb -s %1:5555 shell pm list packages > tv-apps.txt
echo Saved to tv-apps.txt
