package com.devkorea1m.weatherwake.util

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import com.devkorea1m.weatherwake.data.model.AlarmEntity
import com.devkorea1m.weatherwake.runtime.WeatherWakeRuntime
import com.devkorea1m.weatherwake.worker.WeatherCheckWorker

object AlarmScheduler {

    const val EXTRA_ALARM_ID     = "alarm_id"
    const val EXTRA_MOVED_REASON = "moved_reason"
    const val EXTRA_IS_MOVED     = "is_moved"
    const val EXTRA_SOUND_URI    = "sound_uri"
    const val EXTRA_REPEAT_DAYS  = "repeat_days"

    /** 앞당기기 전의 원래 시각 (epoch ms) */
    const val EXTRA_ORIGINAL_MS  = "original_ms"

    /** "5분 더" 로 다시 울리는 것인지 */
    const val EXTRA_IS_SNOOZE    = "is_snooze"

    /** "5분 더" PendingIntent requestCode = alarmId + 이 값 */
    private const val SNOOZE_REQUEST_OFFSET = 30000

    /**
     * 알람 등록 (또는 갱신).
     *
     * 날씨 연동이 켜진 알람이면 "알람 시각 90분 전" WeatherCheckWorker 도 같이 (재)예약한다.
     * AlarmReceiver 가 발동 후 이 함수로 다음 날 알람을 재예약할 때도 Worker 가 같이 등록돼야
     * 다음 날 날씨 감지 앞당김이 동작한다.
     *
     * @param advanceMinutes 앞당길 분 (0이면 원래 시각)
     * @param fromMs         "이 시각 이후"의 첫 발동을 찾는다. 앞당겨 울렸다면
     *                       [RingRecord.searchFromMs] 를 넘겨 원래 시각에 또 울리는 것을 막는다.
     */
    fun schedule(
        context: Context,
        alarm: AlarmEntity,
        advanceMinutes: Int = 0,
        movedReason: String = "",
        fromMs: Long = System.currentTimeMillis(),
        scheduleWeatherCheck: Boolean = true
    ) {
        val ringMs = DateTimeUtils.nextAlarmTimeMs(alarm, advanceMinutes, fromMs)
        arm(context, ArmedAlarm(alarm, ringMs, ringMs + advanceMinutes * 60_000L, movedReason))

        // 날씨 연동 알람이면 해당 알람의 다음 "90분 전 날씨 체크" Worker 도 같이 재예약.
        // (AlarmReceiver 가 발동 후 이 함수를 부를 때도 다음 날 Worker 가 함께 예약됨.)
        // WeatherCheckWorker 가 스스로 알람을 옮길 때는 scheduleWeatherCheck=false 로 부른다.
        // (실행 중인 Worker 를 REPLACE 로 자기 자신이 취소하는 것을 막기 위함)
        // fromMs 를 그대로 넘겨야 "방금 울린 오늘 알람" 이 아니라 다음 알람 기준으로 체크가 잡힌다.
        if (scheduleWeatherCheck && alarm.isEnabled && alarm.weatherTrigger) {
            WeatherCheckWorker.scheduleFor(context, alarm, fromMs)
        }
    }

    /** [armed] 를 AlarmManager 에 걸고 적어 둔다. 비밀번호를 풀기 전에도 쓸 수 있다. */
    fun arm(context: Context, armed: ArmedAlarm) {
        val alarmId = armed.alarm.id
        val intent = Intent(context, WeatherWakeRuntime.alarmReceiverClass).apply {
            putExtra(EXTRA_ALARM_ID, alarmId)
            putExtra(EXTRA_MOVED_REASON, armed.reason)
            putExtra(EXTRA_IS_MOVED, armed.isMoved)
            putExtra(EXTRA_SOUND_URI, armed.alarm.soundUri)
            putExtra(EXTRA_REPEAT_DAYS, armed.alarm.repeatDays)
            putExtra(EXTRA_ORIGINAL_MS, armed.originalMs)
            putExtra(EXTRA_IS_SNOOZE, armed.snooze)
        }
        // 알람 발동 시 AlarmReceiver로 브로드캐스트를 보내는 실제 operation
        val operationPi = PendingIntent.getBroadcast(
            context, requestCode(alarmId, armed.snooze), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // 상태바 알람 아이콘을 탭했을 때 열리는 showIntent.
        // 반드시 Activity PendingIntent여야 한다:
        //  - BroadcastReceiver를 넣으면 일부 기기에서 setAlarmClock()의
        //    "백그라운드 Activity 시작 허용" 예외 조건이 제대로 적용되지 않는다.
        //  - 이 showIntent 덕분에 시스템이 이 앱을 "알람 시계 앱"으로 인식하고
        //    화면이 꺼진 상태에서도 AlarmReceiver → startActivity() 및
        //    fullScreenIntent 발동을 허용한다.
        val showPi = PendingIntent.getActivity(
            context,
            alarmId + 50000,  // operationPi와 requestCode 충돌 방지
            Intent(context, WeatherWakeRuntime.mainActivityClass),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // 먼저 걸고 나서 적는다. 적다가 문제가 나도 알람은 울려야 한다.
        try {
            context.getSystemService(AlarmManager::class.java).setAlarmClock(
                AlarmManager.AlarmClockInfo(armed.ringMs, showPi),  // showIntent = Activity
                operationPi                                          // operation  = BroadcastReceiver
            )
        } catch (e: SecurityException) {
            // Android 12 에서 "알람 및 리마인더" 권한을 끈 경우. 메인 화면이 안내하고, 다시 켜면 BootReceiver 가 건다.
            Log.e("AlarmScheduler", "exact alarm not allowed", e)
            return
        }
        ArmedAlarms.save(context, armed)
    }

    /** 이 알람의 예약이 시스템에 남아 있는지. 강제 종료나 새 휴대폰으로 옮긴 뒤에는 없다. */
    fun hasPendingAlarm(context: Context, alarmId: Int): Boolean = pendingAlarm(context, alarmId, snooze = false) != null

    /** 알람 취소 — "5분 더" 와 90분 전 날씨 체크도 같이 취소 */
    fun cancel(context: Context, alarmId: Int) {
        val alarmManager = context.getSystemService(AlarmManager::class.java)
        for (snooze in listOf(false, true)) {
            pendingAlarm(context, alarmId, snooze)?.let {
                alarmManager.cancel(it)
                it.cancel()
            }
        }
        ArmedAlarms.forget(context, alarmId)
        WeatherCheckWorker.cancelFor(context, alarmId)
    }

    private fun pendingAlarm(context: Context, alarmId: Int, snooze: Boolean): PendingIntent? =
        PendingIntent.getBroadcast(
            context, requestCode(alarmId, snooze), Intent(context, WeatherWakeRuntime.alarmReceiverClass),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )

    private fun requestCode(alarmId: Int, snooze: Boolean) = if (snooze) alarmId + SNOOZE_REQUEST_OFFSET else alarmId
}
