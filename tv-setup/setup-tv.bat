@echo off
REM Installs HQ Launcher on the TV and makes it the home screen.
REM Usage: setup-tv.bat <TV-IP-address> [HQLauncher.apk]

set APK=%2
if "%APK%"=="" set APK=HQLauncher.apk
if "%1"=="" (echo Usage: setup-tv.bat 192.168.1.50 [HQLauncher.apk] & exit /b 1)

echo Connecting to %1 (press Allow on the TV if it asks)...
adb connect %1:5555
timeout /t 2 >nul
adb -s %1:5555 install -r "%APK%"

echo Allowing Kids mode to see which app is open and to come back to the front...
adb -s %1:5555 shell appops set com.adbhi.hqlauncher GET_USAGE_STATS allow
adb -s %1:5555 shell appops set com.adbhi.hqlauncher SYSTEM_ALERT_WINDOW allow

echo Turning off Google's home screen (undo any time with restore-tv.bat)...
adb -s %1:5555 shell pm disable-user --user 0 com.google.android.apps.tv.launcherx
adb -s %1:5555 shell pm disable-user --user 0 com.google.android.tvlauncher
adb -s %1:5555 shell pm disable-user --user 0 com.google.android.tvrecommendations

adb -s %1:5555 shell am start -a android.intent.action.MAIN -c android.intent.category.HOME
echo Done. Press Home on the remote.
