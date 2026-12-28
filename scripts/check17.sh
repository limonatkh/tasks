#!/bin/bash
# 0.46: today's tasks on the phone wallpaper. Update, turn on, change after a tick, a new day, the user's own wallpaper, turn off.
mkdir -p shots
exec > >(tee shots/run.log) 2>&1
set -x
P=com.imad.planner; R=shots/results.txt; : > $R
A() { timeout 60 adb "$@"; }
say() { echo "== $*" >> $R; }
sql() { A shell "sqlite3 /data/data/$P/databases/planner-v2.db \"$1\"" | tr -d '\r'; }
spot() { A shell uiautomator dump /sdcard/u.xml >/dev/null; A pull /sdcard/u.xml /tmp/u.xml >/dev/null; python3 scripts/find.py /tmp/u.xml "$1"; }
tap() { local xy; xy=$(spot "$1"); echo "tap $1 -> $xy" | tee -a $R; [ -n "$xy" ] && A shell input tap $xy; }
shot() { sleep "${2:-4}"; A exec-out screencap -p > "shots/$1.png"; }
go() { A shell "am start -S -n $P/.MainActivity ${1:+--es open '$1'}"; }
leave() { A shell am start -a android.settings.DATE_SETTINGS; sleep "${1:-9}"; }
prefs() { A shell cat /data/data/$P/shared_prefs/wall.xml | grep -E "where|stopped|\"id|error" >> $R; }
walls() { A shell "ls -l /data/system/users/0/ | grep wallpaper" >> $R; for f in wallpaper wallpaper_lock wallpaper_orig wallpaper_lock_orig; do A pull /data/system/users/0/$f shots/$1-$f.png 2>/dev/null; done; }
A root; sleep 3
A shell pm disable-user --user 0 com.google.android.apps.nexuslauncher || true
A shell settings put global auto_time 0
A shell "date $(A shell date +%m%d | tr -d '\r')1000$(A shell date +%Y | tr -d '\r').00"
A install old.apk; A shell pm grant $P android.permission.POST_NOTIFICATIONS; go; sleep 10
C="select (select count(*) from tasks), (select count(*) from goals), (select count(*) from rules)"
say before; sql "$C" >> $R; A shell am force-stop $P
A install -r android/build/outputs/apk/release/app-release.apk | tail -1 >> $R
go; sleep 8; say after; sql "$C" >> $R
say off by default: nothing set; leave 5; A shell cat /data/data/$P/shared_prefs/wall.xml >> $R; walls 0-before
go settings; shot 01-settings 6; go settings:wall; shot 02-off 7
tap "text:الثنتين"; shot 03-ask 2; tap "text:غيّرها"; shot 04-on 3
leave; say both on; prefs; walls 1-on
A shell locksettings set-disabled false; A shell input keyevent KEYCODE_SLEEP; sleep 4; A shell input keyevent KEYCODE_WAKEUP; shot 05-lockscreen 4; A shell wm dismiss-keyguard; sleep 2; leave 3
ID=$(sql "select id from tasks where state='planned' order by planned limit 1"); say tick $ID
front() { A shell dumpsys window | grep mCurrentFocus | tr -d "\r" >> $R; }
front
A shell "am broadcast -n $P/.ActionReceiver -a $P.DONE --es task '$ID' --ei notification 1" ; sleep 8
front; sql "select count(*) from tasks where state='done'" >> $R; walls 2-ticked
say new day; A shell "date $(A shell date +%m%d | tr -d '\r')2359$(A shell date +%Y | tr -d '\r').40"; sleep 120; A shell date >> $R; front; prefs; walls 3-newday
say the user put another wallpaper; A shell am force-stop $P; A shell "sed -i 's/name=\"id2\" value=\"[0-9]*\"/name=\"id2\" value=\"999999\"/' /data/data/$P/shared_prefs/wall.xml"
go; sleep 7; leave; prefs; go settings:wall; shot 06-own 7
A push shots/02-off.png /sdcard/Pictures/test.png; A shell content call --uri content://media --method scan_volume --arg external_primary; sleep 2
tap "text:صورة من"; shot 07-picker 5; A shell input tap 180 1450; shot 08-photo 6
tap "text:مطفية"; sleep 2; leave; say off; prefs; walls 4-off
A logcat -d -s Wall:I AndroidRuntime:E > shots/log.txt; grep Wall shots/log.txt >> $R; grep -E "Process:" shots/log.txt >> $R
cat $R
