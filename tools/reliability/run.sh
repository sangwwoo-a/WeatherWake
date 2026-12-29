#!/usr/bin/env bash
# 알람 신뢰성 시험. 시계를 옮기거나 재부팅해서 알람이 실제로 울리는지 본다.
#
# 준비
#   - 관리자 권한(adb root)이 되는 에뮬레이터 하나만 켠다. 사용자 휴대폰에는 쓰지 않는다(시계, PIN, 알람을 바꾼다).
#   - local.properties 에 weather.override=RAIN 을 넣고 `./gradlew -I tools/reliability/side-by-side.gradle clean :app-kr:assembleDebug`
#     (clean 이 없으면 옛 값이 남는다). 끝나면 weather.override 를 비운다.
# 실행
#   APK=빌드한.apk bash tools/reliability/run.sh            전부 (약 40분)
#   APK=빌드한.apk bash tools/reliability/run.sh s2 t8      고른 것만
#   t24 는 OLD=이전버전.apk 도 있어야 한다. 그 파일도 weather.override=RAIN 으로 만든다(아니면 앞당김이 없어 실패로 나온다).
# s 로 시작하는 것은 나온 값 옆의 "맞는 답" 과 비교해서 읽고, t 는 통과/실패를 적는다.
export MSYS_NO_PATHCONV=1
# -e: 에뮬레이터에만 보낸다. 시험 도중 휴대폰을 꽂아도 PIN, 시계, 재부팅 명령이 휴대폰에 가지 않는다.
A="${ADB:-$HOME/AppData/Local/Android/Sdk/platform-tools/adb.exe} -e"
P=${P:-com.devkorea1m.weatherwake.deftest}; C=com.devkorea1m.weatherwake
S=${OUT:-${TMPDIR:-/tmp}}   # 화면 사진을 두는 곳

D(){ $A shell "run-as $P sqlite3 databases/weatherwake.db \"$1\"" | tr -d '\r'; }
clock(){ $A shell "date @$(date -u -d "$1" +%s) >/dev/null"; sleep ${2:-3}; }
boot(){ $A shell am broadcast -a android.intent.action.TIMEZONE_CHANGED -n $P/$C.BootReceiver >/dev/null; sleep 4; }
next(){ $A shell dumpsys alarm | tr -d '\r' | awk -v p="$P" '/^ *(RTC|ELAPSED)[A-Z_]* #/{r=index($0,p)>0} r&&/tag=/{t=$0} r&&/origWhen=/{ if(t ~ /AlarmReceiver/){match($0,/origWhen=[0-9-]+ [0-9:]+/); print substr($0,RSTART+9,16)} }' | sort | tr '\n' ',' ; }
ringing(){ $A shell dumpsys activity services $P | grep -q 'isForeground=true' && echo 울림 || echo 조용; }
svc(){ $A shell am start-foreground-service -n $P/$C.AlarmService -a $C.ACTION_$1 --ei alarm_id_action ${2:-1} >/dev/null 2>&1; sleep 2; }
fresh(){ # fresh "시각" "insert 값들 (id,hour,minute,days,weather)"
 $A shell am force-stop $P; $A shell "run-as $P rm -f shared_prefs/weather_check_log.xml"; $A shell rm -f /data/user_de/0/$P/shared_prefs/armed_alarms.xml; clock "$1" 1
 D "delete from alarms;"; shift
 for v in "$@"; do IFS=, read i h m d w <<< "$v"
 D "insert into alarms(id,hour,minute,repeatDays,label,isEnabled,weatherTrigger,rainAdvanceMin,snowAdvanceMin,isMoved,movedReason,soundUri,soundName,rainSensitivity,snowSensitivity,repeatMode,repeatAnchor) values($i,$h,$m,$d,'t$i',1,$w,30,30,0,'','${SOUND:-}','',2,2,0,0);"; done; boot; }
setup(){ $A root >/dev/null; sleep 2; $A shell settings put global auto_time 0; $A shell settings put global auto_time_zone 0; $A shell setprop persist.sys.timezone GMT
 $A uninstall $P >/dev/null; $A install $1 >/dev/null; $A shell pm grant $P android.permission.POST_NOTIFICATIONS; $A shell pm grant $P android.permission.ACCESS_COARSE_LOCATION
 $A shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 6
 $A shell "run-as $P sh -c 'mkdir -p shared_prefs; cat > shared_prefs/location_prefs.xml'" <<< '<?xml version="1.0" encoding="utf-8" standalone="yes" ?><map><boolean name="use_gps" value="false" /><string name="label">x</string><float name="lat" value="37.56" /><float name="lon" value="126.97" /></map>'; }
waitboot(){ $A wait-for-device; until [ "$($A shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; do sleep 2; done; $A root >/dev/null; sleep 12; $A wait-for-device; }
snd(){ $A shell dumpsys audio | grep -c 'USAGE_ALARM.*state:started\|state:started.*USAGE_ALARM'; }
ok(){ [ "$2" = "$3" ] && echo "통과 | $1 | $2" || echo "실패 | $1 | 나온 값: $2 / 맞는 값: $3"; }
real(){ $A shell "date @$(date +%s) >/dev/null"; sleep 1; }
at(){ date -u -d "+$1 min" "+%Y-%m-%d %H:%M"; }     # 지금부터 n분 뒤
hm(){ date -u -d "+$1 min" "+%-H,%-M"; }
now0(){ date -u "+%Y-%m-%d %H:%M:%S"; }
unlockpin(){ $A shell input keyevent 224; $A shell wm dismiss-keyguard; sleep 2; $A shell input text 1234; $A shell input keyevent 66; sleep 15; }

s1(){ fresh "2027-01-12 23:50:00" 1,23,58,127,0; echo "① 23:58 매일, 5분 더로 자정 넘김 | 처음: $(next)"; clock "2027-01-12 23:57:55" 9; echo "   $(ringing)"; svc SNOOZE; echo "   5분 더: $(next)"; clock "2027-01-13 00:02:55" 12; echo "   $(ringing)"; svc DISMISS; echo "   그다음: $(next)  (맞는 답 01-13 23:58)"; }
s2(){ fresh "2027-01-12 23:00:00" 1,0,10,127,1; sleep 5; echo "② 00:10 매일, 비로 30분 앞당김 | $(next)"; clock "2027-01-12 23:38:15" 112; echo "   $(ringing)"; svc DISMISS; echo "   그다음: $(next)  (맞는 답 01-14 00:10)"; }
s3(){ fresh "2027-01-13 06:50:00" 1,7,0,127,0 2,7,0,127,0; echo "③ 같은 시각 두 알람 | $(next)"; clock "2027-01-13 06:59:55" 12; echo "   $(ringing), 소리 $($A shell dumpsys audio | grep -c 'USAGE_ALARM.*state:started\|state:started.*USAGE_ALARM')개"; svc DISMISS; sleep 1; echo "   끈 뒤 $(ringing), 남은 소리 $($A shell dumpsys audio | grep -c 'USAGE_ALARM.*state:started\|state:started.*USAGE_ALARM')개 (맞는 답 0)"; }
s4(){ fresh "2027-01-13 06:00:00" 1,7,0,127,1; sleep 5; echo "④ 앞당겨 6:30에 울린 뒤 시각 동기화 | $(next)"; clock "2027-01-13 06:28:15" 112; echo "   $(ringing)"; svc DISMISS; echo "   끈 뒤: $(next)"; clock "2027-01-13 06:35:00" 6; echo "   동기화 뒤: $(next)  (맞는 답 01-14 07:00)"; }
s5(){ fresh "2027-01-13 06:00:00" 1,7,0,127,1; sleep 5; echo "⑤ 앞당겨 둔 뒤 인터넷 없이 시각 동기화 | $(next)"; $A shell cmd connectivity airplane-mode enable; sleep 8; clock "2027-01-13 06:10:00" 6; echo "   동기화 뒤: $(next)  (맞는 답 01-13 06:30)"; $A shell cmd connectivity airplane-mode disable; sleep 8; }
s6(){ fresh "2027-01-13 06:50:00" 1,7,0,0,0; echo "⑥ 한 번 알람이 울리는 중 시각 동기화 | $(next)"; clock "2027-01-13 06:59:55" 12; clock "2027-01-13 07:00:30" 6; svc DISMISS; echo "   끈 뒤: 켜짐=$(D 'select isEnabled from alarms') 예약=$(next)  (맞는 답 0, 없음)"; }
s7(){ SOUND=content://media/external/audio/media/999999 fresh "2027-01-13 06:50:00" 1,7,0,127,0; clock "2027-01-13 06:59:55" 12; echo "⑦ 고른 소리 파일이 지워짐 | $(ringing), 소리 $($A shell dumpsys audio | grep -c 'USAGE_ALARM.*state:started\|state:started.*USAGE_ALARM')개 (맞는 답 1)"; svc DISMISS; }
s8(){ fresh "2027-01-13 05:00:00" 1,7,0,127,0; $A shell locksettings set-pin 1234 >/dev/null; $A reboot; sleep 5; waitboot; echo "⑧ 잠금(PIN) 걸린 채 재부팅, 아직 안 풂 | $($A shell dumpsys user | grep -m1 -oE 'RUNNING_[A-Z]+') 예약=$(next)  (맞는 답 07:00)"
 clock "2027-01-13 06:59:55" 14; echo "   07:00에 $(ringing)"; svc DISMISS; echo "   끈 뒤 $(ringing), 예약=$(next)"
 $A shell input keyevent 224; $A shell wm dismiss-keyguard; sleep 2; $A shell input text 1234; $A shell input keyevent 66; sleep 15; echo "   푼 뒤 $($A shell dumpsys user | grep -m1 -oE 'RUNNING_[A-Z]+') 예약=$(next)  (맞는 답 01-14 07:00)"; $A shell locksettings clear --old 1234 >/dev/null; }
s9(){ fresh "2027-01-13 05:00:00" 1,7,0,127,0; $A shell am force-stop $P; echo "⑨ 강제 종료 직후 예약=$(next)"; $A shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 7; echo "   앱을 다시 연 뒤 예약=$(next)  (맞는 답 07:00)"; }
s10(){ $A shell input keyevent 224; $A shell wm dismiss-keyguard; $A shell input keyevent 3; fresh "2027-01-13 06:50:00" 1,7,0,127,0; $A shell input keyevent 3; clock "2027-01-13 06:59:55" 12; $A shell cmd statusbar expand-notifications; sleep 2; $A exec-out screencap -p > $S/s10a.png
 B=$($A shell "uiautomator dump /sdcard/u.xml >/dev/null 2>&1; cat /sdcard/u.xml" | tr '>' '\n' | grep -m1 'WeatherWake ⏰' | grep -oE '\]\[[0-9]+,[0-9]+' | grep -oE '[0-9]+$'); echo "⑩ 알림 y=$B"; $A shell input swipe 200 ${B:-600} 1070 ${B:-600} 150; sleep 2; $A shell cmd statusbar collapse; sleep 1
 echo "   밀어 지운 뒤 $(ringing), 알림 $($A shell dumpsys notification | grep -c "NotificationRecord.*pkg=$P.*id=1001")개"; $A shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 6; echo "   앱을 열면: $($A shell dumpsys activity activities | grep -m1 topResumedActivity | grep -oE '\.[A-Za-z]+Activity' | tail -1)  (맞는 답 .AlarmRingActivity)"; svc DISMISS; }
t8(){ $A shell locksettings set-pin 1234 >/dev/null; T=$(at 4); fresh "$(now0)" 1,$(hm 4),127,0 2,$(hm 5),0,0; sleep 15; $A reboot; sleep 5; waitboot; L=$($A shell dumpsys user | grep -m1 -oE 'RUNNING_[A-Z]+'); ok "PIN 잠긴 채 재부팅($L): 예약" "$(next)" "$T,$(date -u -d "$T 1 min" '+%Y-%m-%d %H:%M'),"
 for i in $(seq 100); do [ "$(ringing)" = 울림 ] && break; sleep 2; done; ok "  제시각에 울림 ($(now0))" "$(ringing) $(snd)" "울림 1"; $A exec-out screencap -p > $S/locked.png; svc DISMISS 1; ok "  끄면 다음 날로" "$(ringing) $(next)" "조용 $(date -u -d "$T 1 min" '+%Y-%m-%d %H:%M'),$(date -u -d "$T 1 day" '+%Y-%m-%d %H:%M'),"
 for i in $(seq 60); do [ "$(ringing)" = 울림 ] && break; sleep 2; done; svc DISMISS 2; unlockpin; ok "  잠금을 푼 뒤(한 번 알람은 꺼짐)" "$($A shell dumpsys user | grep -m1 -oE 'RUNNING_[A-Z]+') $(D 'select isEnabled from alarms order by id' | tr '\n' ' ')$(next)" "RUNNING_UNLOCKED 1 0 $(date -u -d "$T 1 day" '+%Y-%m-%d %H:%M'),"; $A shell locksettings clear --old 1234 >/dev/null; }
t11(){ fresh "2027-01-13 06:50:00" 1,7,0,127,0; clock "2027-01-13 07:00:20" 9; ok "시계가 알람 시각을 건너뛰어 맞춰짐" "$(ringing)" 울림; svc DISMISS; }
t12(){ fresh "$(now0)" 1,$(hm 1),127,0; until [ "$(ringing)" = 울림 ]; do sleep 2; done; svc SNOOZE; W=$(next); $A reboot; sleep 5; waitboot; sleep 5; ok "5분 더 누른 뒤 재부팅" "$(next)" "$W"; }
t13(){ fresh "$(now0)" 1,$(hm 60),127,1; sleep 5; W=$(next); $A shell cmd connectivity airplane-mode enable; sleep 3; $A reboot; sleep 5; waitboot; sleep 5; ok "비로 앞당겨 둔 뒤 인터넷 없이 재부팅 ($(at 60) 알람)" "$(next)" "$W"; $A shell cmd connectivity airplane-mode disable; }
t14(){ fresh "2027-01-13 05:40:00" 1,7,0,127,1; sleep 5; $A install -r $APK >/dev/null; sleep 8; ok "비로 앞당겨 둔 뒤 앱 업데이트" "$(next)" "2027-01-13 06:30,"; }
t15(){ $A shell service call alarm 3 s16 GMT >/dev/null; fresh "2027-01-13 05:40:00" 1,7,0,127,0; $A shell service call alarm 3 s16 Asia/Seoul >/dev/null; sleep 6; ok "시간대 변경($($A shell getprop persist.sys.timezone | tr -d '\r')) 뒤 그 나라 7시" "$(next)" "2027-01-14 07:00,"; $A shell service call alarm 3 s16 GMT >/dev/null; sleep 4; }
t16(){ O=$($A shell settings get system alarm_alert | tr -d '\r'); $A shell "content delete --uri content://settings/system/alarm_alert"; $A shell "settings delete system alarm_alert" >/dev/null; ok "휴대폰 알람음을 비움" "$($A shell settings get system alarm_alert | tr -d '\r')" "null"; fresh "2027-01-13 06:50:00" 1,7,0,127,0; clock "2027-01-13 06:59:55" 11; ok "  그래도 소리가 남" "$(ringing) $(snd)" "울림 1"; svc DISMISS; $A shell "settings put system alarm_alert '$O'"; }
t17(){ $A shell cmd notification set_dnd none; fresh "2027-01-13 06:50:00" 1,7,0,127,0; clock "2027-01-13 06:59:55" 11; ok "방해 금지 '모두 차단' 중(소리는 시스템이 막음, 앱은 안 죽음)" "$(ringing)" 울림; $A shell cmd notification set_dnd off; sleep 5; ok "  차단이 풀리면 소리가 남" "$(ringing) $(snd)" "울림 1"; svc DISMISS; ok "  끄면 조용" "$(ringing) $(snd)" "조용 0"; }
t18(){ $A shell pm revoke $P android.permission.POST_NOTIFICATIONS; $A shell pm revoke $P android.permission.ACCESS_COARSE_LOCATION; $A shell cmd connectivity airplane-mode enable; sleep 6; fresh "2027-01-13 05:40:00" 1,7,0,127,1; clock "2027-01-13 06:59:55" 12; ok "비행기 모드+위치·알림 거부" "$(ringing) $(snd)" "울림 1"; $A shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 6; ok "  알림 거부 때 앱을 열면 끄는 화면" "$($A shell dumpsys activity activities | grep -m1 topResumedActivity | grep -oE '\.[A-Za-z]+Activity' | tail -1)" .AlarmRingActivity; svc DISMISS; $A shell cmd connectivity airplane-mode disable; $A shell pm grant $P android.permission.POST_NOTIFICATIONS; $A shell pm grant $P android.permission.ACCESS_COARSE_LOCATION; sleep 8; }
t19(){ fresh "2027-01-13 05:00:00" 1,7,0,127,0; $A shell input keyevent 223; sleep 2; $A shell dumpsys battery unplug >/dev/null; $A shell cmd deviceidle enable >/dev/null; $A shell cmd deviceidle force-idle deep; ok "깊은 절전 상태" "$($A shell cmd deviceidle get deep | tr -d '\r')" IDLE; clock "2027-01-13 06:59:50" 18; ok "  그 뒤 제시각에 울림" "$(ringing) $(snd)" "울림 1"; $A shell cmd deviceidle unforce >/dev/null; $A shell dumpsys battery reset; $A shell input keyevent 224; svc DISMISS; }
t20(){ fresh "2027-01-13 06:50:00" 1,7,0,0,0 2,7,1,127,0; clock "2027-01-13 06:59:55" 12; clock "2027-01-13 07:00:55" 12; ok "한 번 알람이 울리는 중 다른 알람" "$(ringing) $(snd)" "울림 1"; svc DISMISS 2; ok "  둘 다 정리됨" "$(ringing) $(snd) $(D 'select isEnabled from alarms order by id' | tr '\n' ' ')$(next)" "조용 0 0 1 2027-01-14 07:01,"; }
t21(){ $A root >/dev/null; sleep 2; real; fresh "$(now0)" 1,$(hm 2),127,0; W=$(next); T=$(date -u -d "${W%,}" +%s); while [ $(( T - $(date +%s) )) -gt 4 ]; do sleep 1; done; $A reboot; sleep 5; $A wait-for-device; until [ "$($A shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; do sleep 1; done; R=조용; for i in $(seq 40); do [ "$(ringing)" = 울림 ] && [ "$(snd)" = 1 ] && { R=울림; break; }; sleep 2; done; ok "재부팅하는 사이 지난 알람($W)이 켜지자 울림 ($(now0))" $R 울림; $A root >/dev/null; sleep 2; svc DISMISS; ok "  다음 울림은 내일" "$(next)" "$(date -u -d "@$((T+86400))" '+%Y-%m-%d %H:%M'),"; }
t22(){ real; fresh "2027-01-13 06:50:00" 1,7,0,127,0; clock "2027-01-13 06:59:55" 12; B="$(ringing) $(snd)"; $A shell "kill -9 \$(pidof $P)"; sleep 25; ok "울리는 중 메모리 부족으로 앱이 죽음 (전: $B)" "$(ringing) $(snd)" "울림 1"; svc DISMISS; sleep 3; ok "  그 뒤 끄기" "$(ringing) $(snd)" "조용 0"; $A shell "kill -9 \$(pidof $P)"; sleep 25; ok "  끈 뒤 다시 살아나 울리지 않음" "$(ringing) $(snd)" "조용 0"; }
t23(){ $A shell cmd notification set_dnd alarms; fresh "2027-01-13 06:50:00" 1,7,0,127,0; clock "2027-01-13 06:59:55" 11; ok "방해 금지 '알람만 허용'" "$(ringing) $(snd)" "울림 1"; svc DISMISS; $A shell cmd notification set_dnd off; }
t24(){ # 1.2.11 에서 비로 앞당겨 둔 채 새 버전으로 업데이트
 setup $OLD; fresh "2027-01-13 05:40:00" 1,7,0,127,1 2,8,0,62,0; sleep 6; W=$(next); $A install -r $APK >/dev/null; sleep 10; ok "1.2.11에서 업데이트해도 앞당김·알람 유지" "$(next)" "$W"; clock "2027-01-13 06:29:55" 12; ok "  앞당긴 시각에 울림" "$(ringing) $(snd)" "울림 1"; svc DISMISS; ok "  그날 7시에 또 울리지 않음" "$(next)" "2027-01-13 08:00,2027-01-14 07:00,"; }

setup "$APK"; $A logcat -b crash -c
for t in ${@:-s1 s2 s3 s4 s5 s6 s7 s9 s10 t8 t11 t12 t13 t14 t15 t16 t17 t18 t19 t20 t21 t22 t23}; do $t; done
echo "앱이 죽은 횟수: $($A logcat -d -b crash | grep -c "Process: $P")"
