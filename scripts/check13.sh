#!/bin/bash
# 0.44, short: what the Today card says when the period has no tasks and earlier ones are not ticked; undo of the check-in.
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
go() { A shell am start -S -n $P/.MainActivity ${1:+--es open "$1"}; }
DONE="select count(*) from tasks where state='done'"
A root; sleep 3
A shell pm disable-user --user 0 com.google.android.apps.nexuslauncher || true
A shell settings put global auto_time 0
A shell "date $(A shell date +%m%d | tr -d '\r')2000$(A shell date +%Y | tr -d '\r').00"
A install old.apk; A shell pm grant $P android.permission.POST_NOTIFICATIONS; go; sleep 10; A shell am force-stop $P
A install -r android/build/outputs/apk/release/app-release.apk | tee -a $R
go widget; shot 01-widget 9
A shell am force-stop $P
sql "update tasks set period='dhuhr' where state='planned'"
U=$(A shell stat -c %u /data/data/$P | tr -d '\r'); A shell "chown $U:$U /data/data/$P/databases/*"; A shell restorecon -R /data/data/$P/databases
go; shot 02-today-waiting 8
say periods; sql "select period, state, count(*) from tasks group by 1,2" >> $R
tap "text:علّم اللي خلّصته"; shot 03-list 3
for i in 1 2; do tap "text:$([ $i = 1 ] && echo قراءة || echo بودكاست)"; sleep 1; done
shot 04-two-picked 1; tap "text:سجّل إني"; sleep 3; sql "$DONE" >> $R; shot 05-saved 1
tap "text:يلا نكمّل"; sleep 1; tap "text:تراجع"; sleep 4; say after undo; sql "$DONE" >> $R; shot 06-undone 1
go widget; shot 07-widget-empty 7
A logcat -d -b crash > shots/crash.txt; grep -E "Process:|FATAL" shots/crash.txt >> $R
cat $R
