#!/bin/bash
# 0.45: a task typed the way it is said. Update from the old release, then the new-task window, saving, and "leave it as typed".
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
save() { tap "text:حفظ المهمة"; sleep 4; }
COUNT="select (select count(*) from tasks), (select count(*) from goals), (select count(*) from rules)"
A root; sleep 3
A shell pm disable-user --user 0 com.google.android.apps.nexuslauncher || true
A shell settings put global auto_time 0
A shell "date $(A shell date +%m%d | tr -d '\r')1000$(A shell date +%Y | tr -d '\r').00"
A install old.apk; A shell pm grant $P android.permission.POST_NOTIFICATIONS; go; sleep 10
say before update; sql "$COUNT" >> $R; A shell am force-stop $P
A install -r android/build/outputs/apk/release/app-release.apk | tee -a $R
go; sleep 8; say after update; sql "$COUNT" >> $R
sql "pragma table_info(tasks)" > shots/columns.txt
SHOW="select title, day, period, minutes, pinned, preferMin, time(planned/1000,'unixepoch','localtime') from tasks where title like '%أحمد%' or title like '%الدكتور%' or title like '%اجتماع%' order by title"
go add; shot 01-empty 7; tap "text:اسم المهمة"; shot 01b-keyboard 3
go "add:بكرا العصر اتصل بأحمد 20 دقيقة"; shot 02-understood 7; save; shot 03-saved 1
go "add:بكرا الساعة 5 موعد الدكتور"; shot 04-clock 7; save
go "add:بكرا المغرب اجتماع"; sleep 7; tap "text:لا، خليها"; shot 05-as-typed 2; save
go "add:مشي"; sleep 7; tap "text:متكررة"; shot 06-repeating 2; go tab:0; sleep 6; A shell uiautomator dump /sdcard/u.xml; tap "text:قراءة كتاب"; shot 07-edit 3
say saved; date >> $R; A shell date >> $R; sql "$SHOW" >> $R
A logcat -d -b crash > shots/crash.txt; grep -E "Process:|FATAL" shots/crash.txt >> $R
cat $R
