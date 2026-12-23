#!/bin/bash
# 0.43 -> 0.44: update over the old release, the evening check-in (real alarm), the period note's done button, the widget's
# done button, weekly backup, adhan and prayer times fetched again after being offline, weeks from Friday.
mkdir -p shots
exec > >(tee shots/run.log) 2>&1
set -x
P=com.imad.planner
A() { timeout 60 adb "$@"; }
R=shots/results.txt; : > $R
say() { echo "== $*" >> $R; }
sql() { A shell "sqlite3 /data/data/$P/databases/planner-v2.db \"$1\"" | tr -d '\r'; }
spot() { A shell uiautomator dump /sdcard/u.xml >/dev/null; A pull /sdcard/u.xml /tmp/u.xml >/dev/null; python3 scripts/find.py /tmp/u.xml "$1"; }
tap() { local xy; xy=$(spot "$1"); echo "tap $1 -> $xy" | tee -a $R; [ -n "$xy" ] && A shell input tap $xy; }
shot() { sleep "${2:-4}"; A exec-out screencap -p > "shots/$1.png"; }
go() { A shell am start -S -n $P/.MainActivity ${1:+--es open "$1"}; }
clock() { A shell "date $(A shell date +%m%d | tr -d '\r')$1$(A shell date +%Y | tr -d '\r').$2"; A shell am broadcast -a android.intent.action.TIME_SET -n $P/.BootReceiver; }
DONE="select count(*) from tasks where state='done'"
A root; sleep 3
A shell pm disable-user --user 0 com.google.android.apps.nexuslauncher || true
A shell settings put global auto_time 0
A install old.apk; A shell pm grant $P android.permission.POST_NOTIFICATIONS
clock 2000 00
go; shot 01-old 10
C="select count(*), sum(state='done') from tasks; select count(*) from goals; select count(*) from rules"
say data before; sql "$C" >> $R
A shell am force-stop $P
A install -r android/build/outputs/apk/release/app-release.apk | tee -a $R
A shell dumpsys package $P | grep versionName >> $R
A logcat -c
go; shot 02-today 10
say data after; sql "$C" >> $R
say backup; A shell ls -l /sdcard/Download/SmartLifePlanner >> $R
F=$(A shell ls /sdcard/Download/SmartLifePlanner | head -1 | tr -d '\r'); A pull "/sdcard/Download/SmartLifePlanner/$F" /tmp/b.json
python3 -c "import json;j=json.load(open('/tmp/b.json',encoding='utf-8'));print('backup ok, tasks',len(j['tasks']),'goals',len(j['goals']))" >> $R
go tab:1; sleep 5; tap "text:الأسبوع"; shot 03-week 4
# The widget with its real buttons; a double tap marks one task only.
go widget; shot 04-widget 7
say widget double tap; sql "$DONE" >> $R
xy=$(spot "text:✓ خلصت"); echo "at $xy" >> $R; A shell "input tap $xy; input tap $xy"; sleep 5; sql "$DONE" >> $R; shot 05-widget-after 1
# A period's end with one task left: done from the notification.
T=$(A shell date +%F | tr -d '\r')
ID=$(sql "select id from tasks where day='$T' and state='planned' limit 1"); ID2=$(sql "select id from tasks where day='$T' and state='planned' limit 1 offset 1")
note() { A shell am broadcast -n $P/.AlarmReceiver --es kind period --es period dhuhr --ei id "$1" --es title "check-period" --es text "check" --es open "$2"; }
A shell input keyevent HOME
say period note, one task; sql "$DONE" >> $R
note 5050 "checkin:$ID"; A shell cmd statusbar expand-notifications; shot 06-period-one 4
tap "text:✓ خلصت"; sleep 4; sql "$DONE" >> $R; sql "select state from tasks where id='$ID'" >> $R
note 5051 "checkin:$ID,$ID2"; shot 07-period-many 4
tap "text:✓ علّم اللي خلص"; shot 08-period-list 6
A shell cmd statusbar collapse
# The evening question from its own alarm, an hour before sleep (23:00 by default).
A shell service call notification 1 >/dev/null
clock 2159 00; go; sleep 75
say evening; A shell dumpsys notification --noredact | grep -E "android.title|android.text" | grep -E "شو|مش متعلّمة" | sort -u >> $R
A shell cmd statusbar expand-notifications; shot 09-evening 4
tap "text:شو خلّصت"; shot 10-checkin 6
sql "$DONE" >> $R
tap "after:علّم اللي خلّصته، واكبس"; sleep 1; shot 11-checkin-picked 1
tap "text:سجّل إني"; shot 12-saved 2
sql "$DONE" >> $R; tap "text:تراجع"; sleep 4; sql "$DONE" >> $R
go settings:notify; shot 13-settings 6
# Offline: the adhan and the prayer times fail, then come by themselves.
A shell am force-stop $P
printf "insert or replace into meta(key,value) values('prayerAlarms','{\"fajr\":\"10,1\",\"dhuhr\":\"10,1\"}');\ndelete from meta where key in ('prayers','prayersTried','prayersOnlineAt');\n" > /tmp/q.sql
A push /tmp/q.sql /sdcard/q.sql; A shell "sqlite3 /data/data/$P/databases/planner-v2.db < /sdcard/q.sql"
U=$(A shell stat -c %u /data/data/$P | tr -d '\r'); A shell "chown $U:$U /data/data/$P/databases/*"; A shell restorecon -R /data/data/$P/databases
A shell svc wifi disable; A shell svc data disable; sleep 5
A logcat -c; go; sleep 65
say offline; A shell dumpsys jobscheduler | grep -E "AdhanJob" | head -3 >> $R
echo "tried, minutes ago: $(( ( $(A shell date +%s | tr -d '\r') - $(sql "select value from meta where key='prayersTried'") / 1000 ) / 60 )) (about 331 = again in half an hour)" >> $R
A shell svc wifi enable; A shell svc data enable
for i in $(seq 1 30); do sleep 5; A logcat -d -s Adhans:I | grep -q "job fetched=true" && break; done
say online again; A logcat -d -s Adhans:I | grep fetched >> $R
A shell content query --uri content://media/external/audio/media --projection _display_name:_size >> $R
A shell dumpsys jobscheduler | grep -c "AdhanJob" >> $R
A logcat -d -b crash > shots/crash.txt; grep -E "Process:|FATAL" shots/crash.txt >> $R
cat $R
