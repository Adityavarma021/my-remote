#!/bin/sh
# Brings Google's home screen back. Usage: ./restore-tv.sh <TV-IP-address>
TV="$1"
if [ -z "$TV" ]; then echo "Usage: ./restore-tv.sh 192.168.1.50"; exit 1; fi
adb connect "$TV:5555"
sleep 2
adb -s "$TV:5555" shell pm enable com.google.android.apps.tv.launcherx
adb -s "$TV:5555" shell pm enable com.google.android.tvlauncher
adb -s "$TV:5555" shell pm enable com.google.android.tvrecommendations
adb -s "$TV:5555" uninstall com.adbhi.hqlauncher
echo "Google's home screen is back. Press Home on the remote."
