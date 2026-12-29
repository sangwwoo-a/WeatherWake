package com.devkorea1m.weatherwake.worker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.work.await
import com.devkorea1m.weatherwake.data.db.AppDatabase
import com.devkorea1m.weatherwake.util.ArmedAlarms
import com.devkorea1m.weatherwake.util.DateTimeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 알람 90분 전에 울리는 "날씨 확인" 알람을 받아 확인 작업을 바로 시작한다.
 *
 * WorkManager 의 지연 작업은 도즈 중에는 돌지 않는다. 새벽에 폰을 가만히 두면 확인이
 * 알람 직전까지 밀려서 비가 와도 앞당기지 못했다. 그래서 시각은 AlarmManager 가 맞추고
 * (setExactAndAllowWhileIdle), 네트워크 조회는 도즈의 영향을 덜 받는 급한 작업
 * (expedited work)으로 넘긴다.
 */
class WeatherCheckReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        // 작업이 WorkManager DB 에 저장되기 전에 프로세스가 정리되지 않도록 붙잡아 둔다.
        val pending = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val now = System.currentTimeMillis()
                AppDatabase.getInstance(appContext).alarmDao().getActiveWeatherAlarms()
                    .filter { alarm ->
                        val alarmMs = DateTimeUtils.nextAlarmTimeMs(alarm, fromMs = ArmedAlarms.searchFromMs(appContext, alarm.id, now))
                        val checked = WeatherCheckLog.get(appContext, alarm.id)?.alarmMs == alarmMs
                        WeatherCheckRules.isDue(now, alarmMs, checked)
                    }
                    .forEach { WeatherCheckWorker.runNow(appContext, it.id).await() }
            } catch (e: Exception) {
                // 확인이 실패해도 알람은 원래 시각에 울린다. 예비 작업이 5분 뒤 다시 시도한다.
                Log.w(TAG, "weather check start failed: ${e.javaClass.simpleName} ${e.message}")
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        const val TAG = "WeatherCheckReceiver"
    }
}
