#!/bin/bash
# 0.36 → 0.37 (sync added; also used for 0.35 → 0.36): the previous release installed with some data →
# this build installs over it as an update, the data is still there and every main screen opens without a crash →
# an APK signed only with the old key is still refused.
mkdir -p shots
exec > >(tee shots/run.log) 2>&1
set -x
P=com.imad.planner
A() { timeout 60 adb "$@"; }
A root; sleep 3
A shell pm disable-user --user 0 com.google.android.apps.nexuslauncher || true
spot() { A shell uiautomator dump /sdcard/u.xml >/dev/null; A pull /sdcard/u.xml /tmp/u.xml >/dev/null; python3 scripts/find.py /tmp/u.xml "$1"; }
tap() { local xy; xy=$(spot "$1"); echo "tap $1 -> $xy"; [ -n "$xy" ] && A shell input tap $xy; }
shot() { sleep "${2:-4}"; A exec-out screencap -p > "shots/$1.png"; }
ls -la old.apk attack.apk android/build/outputs/apk/release/
A install old.apk | tee shots/install-old.txt
A shell dumpsys package $P | grep -E "versionName|signatures" | tee shots/old-package.txt
A shell pm grant $P android.permission.POST_NOTIFICATIONS
A shell am start -n $P/.MainActivity; sleep 6; A shell am force-stop $P
printf '<?xml version="1.0" encoding="utf-8" standalone="yes" ?>\n<map>\n    <boolean name="unlocked" value="true" />\n</map>\n' > /tmp/lock.xml
A push /tmp/lock.xml /data/data/$P/shared_prefs/lock.xml
U=$(A shell stat -c %u /data/data/$P | tr -d '\r'); A shell chown $U:$U /data/data/$P/shared_prefs/lock.xml
A shell am start -n $P/.MainActivity; shot 01-old-today 8
tap "desc:علّم"; shot 02-old-one-done 3
A shell "sqlite3 /data/data/$P/databases/*.db \"select count(*), sum(state='done') from tasks; select count(*) from meta;\"" | tee shots/db-old.txt || true
A shell am force-stop $P
# The update.
A install -r android/build/outputs/apk/release/app-release.apk 2>&1 | tee shots/install-new.txt
A shell dumpsys package $P | grep -E "versionName|signatures|pastSigs|signing" | tee shots/new-package.txt
A shell pm grant $P android.permission.POST_NOTIFICATIONS
A shell "sqlite3 /data/data/$P/databases/*.db \"select count(*), sum(state='done') from tasks; select count(*) from meta;\"" | tee shots/db-new.txt || true
A shell am start -n $P/.MainActivity; shot 03-new-today-kept 8
for r in tab:1 tab:2 tab:3 week month goal; do A shell am start -S -n $P/.MainActivity --es open $r; shot "04-new-${r/:/-}" 6; done
# The old public key alone must not be able to replace it.
A install -r attack.apk 2>&1 | tee shots/install-attack.txt
A shell dumpsys package $P | grep -E "versionName" | tee shots/after-attack.txt
A logcat -d -b crash > shots/crash.txt
# 0.37: the sync section at the bottom of Settings (not signed in on the emulator).
A shell am start -S -n $P/.MainActivity --es open settings; shot 05-settings 6
A shell am start -S -n $P/.MainActivity --es open settings:sync; shot 06-settings-sync 6
# 0.41: settings in sections.
for k in day tasks look; do A shell am start -S -n $P/.MainActivity --es open settings:$k; shot 12-settings-$k 6; done
A shell am start -S -n $P/.MainActivity --es open settings:day; sleep 6; for i in 1 2 3; do A shell input swipe 540 1800 540 700 250; sleep 1; done; shot 13-settings-day-more 2
A logcat -d -b crash > shots/crash.txt
# 0.39: prayer times from the internet: fetched at start-up when the table runs out; the prayer screen shows it.
sleep 10
A shell "sqlite3 /data/data/$P/databases/*.db \"select key, length(value) from meta where key in ('prayersOnlineAt','prayerCalib','prayers'); select substr(value, -60) from meta where key='prayers';\"" | tee shots/prayers-online.txt || true
A shell am start -S -n $P/.MainActivity --es open prayers; shot 07-prayers 6
for i in 1 2; do A shell input swipe 540 1800 540 900 250; sleep 1; done; shot 08-prayers-online 3
A logcat -d -b crash > shots/crash.txt
# 0.40: the adhan rings from the bundled sound and keeps playing (not cut after a moment); the notifications screen.
# 0.43: both Makkah recordings are fetched, saved among the phone's alarm tones, and ring from there.
: > shots/adhan.txt
for r in adhan adhan:fajr; do
  A logcat -c
  A shell am start -S -n $P/.MainActivity --es open $r
  for i in $(seq 1 30); do sleep 3; A logcat -d -s Adhans:I | grep -q "fetched=" && break; done
  sleep 15
  { echo "== $r"; A logcat -d -s Adhans:I | grep fetched=; A shell dumpsys notification --noredact | grep -iE 'planner_adhan' | grep -iE 'mSound|channel=' | head -8
    A shell dumpsys audio | grep -iE 'state:started' | head -5; } >> shots/adhan.txt || true
  shot "09-${r/:/-}" 1
done
A shell content query --uri content://media/external/audio/media --projection _id:_display_name:_size:duration:is_alarm >> shots/adhan.txt || true
A shell am start -S -n $P/.MainActivity --es open settings; sleep 6
b=""; for i in 1 2 3 4 5 6 7 8; do
  A shell uiautomator dump /sdcard/ui.xml >/dev/null; b=$(A shell cat /sdcard/ui.xml | grep -o 'text="الإشعارات والأصوات[^"]*"[^>]*bounds="[^"]*"' | tail -1 | grep -o 'bounds="[^"]*"' | sed 's/bounds=//; s/"//g; s/\]\[/ /; s/[][]//g; s/,/ /g')
  [ -n "$b" ] && break; A shell input swipe 540 1700 540 900 250; sleep 1
done
echo "button: $b" >> shots/adhan.txt
if [ -n "$b" ]; then set -- $b; A shell input tap $(( ($1+$3)/2 )) $(( ($2+$4)/2 )); fi
shot 10-notify 4
A shell input swipe 540 1800 540 700 250; shot 11-notify-more 2
A logcat -d -b crash > shots/crash.txt
