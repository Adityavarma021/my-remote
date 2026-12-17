#!/bin/sh
# Saves every app on the TV to tv-apps.txt, so you can send it to Claude for the bloatware cleanup.
TV="$1"
if [ -z "$TV" ]; then echo "Usage: ./list-apps.sh 192.168.1.50"; exit 1; fi
adb connect "$TV:5555"
sleep 2
adb -s "$TV:5555" shell pm list packages > tv-apps.txt
echo "Saved to tv-apps.txt"
