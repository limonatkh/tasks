#!/bin/bash
# Only the home-screen widget, drawn inside the app.
mkdir -p shots; P=com.imad.planner
adb root; sleep 3; adb shell pm disable-user --user 0 com.google.android.apps.nexuslauncher || true
adb shell settings put global auto_time 0
adb shell "date $(adb shell date +%m%d | tr -d '\r')2000$(adb shell date +%Y | tr -d '\r').00"
adb install android/build/outputs/apk/release/app-release.apk; adb shell pm grant $P android.permission.POST_NOTIFICATIONS
adb shell am start -n $P/.MainActivity; sleep 12
for i in 1 2; do adb shell am start -S -n $P/.MainActivity --es open widget; sleep 8; adb exec-out screencap -p > shots/widget-$i.png; done
echo done > shots/results.txt
