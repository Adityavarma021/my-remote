@echo off
REM Brings Google's home screen back. Usage: restore-tv.bat <TV-IP-address>
if "%1"=="" (echo Usage: restore-tv.bat 192.168.1.50 & exit /b 1)
adb connect %1:5555
timeout /t 2 >nul
adb -s %1:5555 shell pm enable com.google.android.apps.tv.launcherx
adb -s %1:5555 shell pm enable com.google.android.tvlauncher
adb -s %1:5555 shell pm enable com.google.android.tvrecommendations
adb -s %1:5555 uninstall com.adbhi.hqlauncher
echo Google's home screen is back. Press Home on the remote.
