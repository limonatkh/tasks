#!/bin/bash
# 0.45, short: editing a task that exists keeps its name (nothing is read out of it) and its save works.
mkdir -p shots
exec > >(tee shots/run.log) 2>&1
set -x
P=com.imad.planner; R=shots/results.txt; : > $R
A() { timeout 60 adb "$@"; }
sql() { A shell "sqlite3 /data/data/$P/databases/planner-v2.db \"$1\"" | tr -d '\r'; }
spot() { A shell uiautomator dump /sdcard/u.xml >/dev/null; A pull /sdcard/u.xml /tmp/u.xml >/dev/null; python3 scripts/find.py /tmp/u.xml "$1"; }
tap() { local xy; xy=$(spot "$1"); echo "tap $1 -> $xy" | tee -a $R; [ -n "$xy" ] && A shell input tap $xy; }
shot() { sleep "${2:-4}"; A exec-out screencap -p > "shots/$1.png"; }
A root; sleep 3
A shell pm disable-user --user 0 com.google.android.apps.nexuslauncher || true
A shell settings put global auto_time 0
A shell "date $(A shell date +%m%d | tr -d '\r')1000$(A shell date +%Y | tr -d '\r').00"
A install android/build/outputs/apk/release/app-release.apk; A shell pm grant $P android.permission.POST_NOTIFICATIONS
A shell am start -n $P/.MainActivity; sleep 12; A shell am force-stop $P
sql "update tasks set title='بكرا العصر ' || title where ruleId is not null"
U=$(A shell stat -c %u /data/data/$P | tr -d '\r'); A shell "chown $U:$U /data/data/$P/databases/*"; A shell restorecon -R /data/data/$P/databases
Q="select title, day, period, minutes, pinned, planned from tasks where state='planned' and title like '%قراءة%' order by id"
sql "$Q" > shots/before.txt
A shell am start -S -n $P/.MainActivity --es open menu; shot 01-menu 8
[ -n "$(spot "text:مدة، مجموعة")" ] && tap "text:مدة، مجموعة" || tap "text:تعديل"; shot 02-edit 4
A shell input swipe 540 1900 540 500 300; A shell input swipe 540 1900 540 300 200; A shell input swipe 540 1900 540 300 200; shot 03-edit-end 2
tap "text:حفظ"; sleep 4; shot 04-saved 1
sql "$Q" > shots/after.txt
diff shots/before.txt shots/after.txt >> $R && echo "edit: unchanged after save" >> $R
A logcat -d -b crash > shots/crash.txt; grep -E "Process:|FATAL" shots/crash.txt >> $R
cat $R
