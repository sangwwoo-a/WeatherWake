package com.devkorea1m.weatherwake.worker

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.work.*
import com.devkorea1m.weatherwake.data.db.AppDatabase
import com.devkorea1m.weatherwake.data.model.AlarmEntity
import com.devkorea1m.weatherwake.data.model.WeatherConditionType
import com.devkorea1m.weatherwake.data.repository.AppResult
import com.devkorea1m.weatherwake.domain.WeatherSnapshot
import com.devkorea1m.weatherwake.runtime.WeatherWakeRuntime
import com.devkorea1m.weatherwake.util.AlarmConstants
import com.devkorea1m.weatherwake.util.AlarmScheduler
import com.devkorea1m.weatherwake.util.ArmedAlarms
import com.devkorea1m.weatherwake.util.DateTimeUtils
import com.devkorea1m.weatherwake.util.LocationHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

private const val TAG = "WeatherCheckWorker"

/**
 * 알람 시각 [WEATHER_CHECK_BEFORE_MIN]분 전에 날씨를 확인하고 AlarmManager를 조정하는 Worker
 *
 * 로직:
 * 1. 알람 ID를 InputData로 받아 해당 알람만 처리
 * 2. GPS 또는 저장된 위치로 현재 날씨 API 호출
 * 3. 비/눈 감지 → 알람을 앞당겨 재등록
 * 4. 맑음 & 이미 앞당겨진 상태 → 원래 시각으로 복원
 * 5. 위치/네트워크 실패 시 → 10분 뒤 확인 알람을 다시 걸어 재시도 (앞당길 시간이 남아 있을 때까지)
 * 6. 알람 시각이 이미 지난 경우 → Result.success()로 종료
 * 7. 결론은 [WeatherCheckLog] 에 남기고 [WeatherCheckNotifier] 가 소리 없는 알림으로 알린다
 *
 * 시작 시각은 WorkManager 가 아니라 AlarmManager 가 맞춘다. 이유는 [WeatherCheckReceiver] 참고.
 */
class WeatherCheckWorker(
    private val context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    private val db = AppDatabase.getInstance(context)

    /** API 30 이하에서는 급한 작업이 포그라운드 서비스로 돌아서 이 정보가 없으면 예외가 난다. */
    override suspend fun getForegroundInfo(): ForegroundInfo {
        WeatherCheckNotifier.createChannel(context)
        return ForegroundInfo(
            WeatherCheckNotifier.PROGRESS_NOTIFICATION_ID,
            WeatherCheckNotifier.progressNotification(context)
        )
    }

    override suspend fun doWork(): Result {
        Log.i(TAG, "▶ doWork enter (alarmId input=${inputData.getInt(KEY_ALARM_ID, -1)})")

        if (!WeatherWakeRuntime.isConfigured()) {
            Log.w(TAG, "◂ EXIT retry: runtime not configured (coldstart race)")
            return Result.retry()
        }
        val provider = WeatherWakeRuntime.weatherProvider

        val alarmId = inputData.getInt(KEY_ALARM_ID, -1)
        if (alarmId == -1) {
            Log.w(TAG, "◂ EXIT failure: alarmId missing")
            return Result.failure()
        }

        val alarm = db.alarmDao().getAlarmById(alarmId)
        if (alarm == null) {
            Log.w(TAG, "◂ EXIT failure: no alarm with id=$alarmId in DB")
            return Result.failure()
        }
        Log.i(TAG, "  alarm loaded: id=${alarm.id} ${alarm.hour}:${alarm.minute} " +
                "isEnabled=${alarm.isEnabled} weatherTrigger=${alarm.weatherTrigger} " +
                "isMoved=${alarm.isMoved} rainSens=${alarm.rainSensitivity} rainAdv=${alarm.rainAdvanceMin}")
        if (!alarm.isEnabled || !alarm.weatherTrigger) {
            Log.w(TAG, "◂ EXIT success: alarm disabled or weatherTrigger off")
            return Result.success()
        }

        // 반복 요일을 반영한 "다음 실제 알람" 시각. (이전에는 요일을 무시해서 평일 알람의
        // 체크가 토요일에 돌고, 맑으면 다음 체크가 안 잡혀 월요일 날씨를 아예 안 봤다.)
        val fromMs = ArmedAlarms.searchFromMs(context, alarm.id)
        val alarmMs = DateTimeUtils.nextAlarmTimeMs(alarm, fromMs = fromMs)
        val now = System.currentTimeMillis()
        Log.i(TAG, "  alarmMs=$alarmMs  now=$now  diff=${(alarmMs - now) / 60000}min")
        if (alarmMs <= now) {
            Log.w(TAG, "◂ EXIT success: alarm time already past")
            return Result.success()
        }
        // 다음 알람이 아직 멀면(체크 창보다 30분 이상 일찍 돌았으면) 지금 판단하지 않고
        // 알맞은 시각으로 다시 예약만 한다. 체크 사슬이 끊기지 않게 하는 안전장치.
        val earlyLimitMs = TimeUnit.MINUTES.toMillis(AlarmConstants.WEATHER_CHECK_BEFORE_MIN + 30)
        if (alarmMs - now > earlyLimitMs) {
            Log.w(TAG, "◂ EXIT success: too early for next alarm, rescheduling check")
            scheduleFor(context, alarm, fromMs)
            return Result.success()
        }

        val latLon = if (LocationHelper.isUseGps(context)) {
            LocationHelper.getCurrentLocation(context) ?: LocationHelper.getSavedLocation(context)
        } else {
            LocationHelper.getSavedLocation(context)
        }
        if (latLon == null) {
            Log.w(TAG, "◂ EXIT: no location available")
            return retryLater(alarm, alarmMs)
        }
        Log.i(TAG, "  location: lat=${latLon.lat} lon=${latLon.lon} label=${latLon.label}")

        val override = WeatherWakeRuntime.weatherOverride
        Log.i(TAG, "  override='$override'")
        val weather: WeatherSnapshot = if (override.isNotBlank()) {
            simulatedWeather(override, latLon.label)
        } else {
            // v1.3 부터: 실황 대신 "알람 시각(alarmMs) 의 단기 예보" 조회.
            // 90 분 후 사용자가 실제로 깨어나는 시점의 예보를 기준으로 앞당김 판단.
            Log.i(TAG, "  → calling provider.getForecastAt(alarmMs=$alarmMs)")
            // 예상 못 한 응답으로 예외가 나도 "실패" 로 보고 다시 시도한다.
            val answer = try {
                provider.getForecastAt(latLon.lat, latLon.lon, alarmMs)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppResult.Error(e, e.message.orEmpty())
            }
            when (val r = answer) {
                is AppResult.Success      -> {
                    Log.i(TAG, "  forecast SUCCESS: type=${r.data.conditionType} " +
                            "desc='${r.data.description}' rainMmh=${r.data.rainMmh} snowMmh=${r.data.snowMmh}")
                    r.data
                }
                is AppResult.NetworkError -> {
                    Log.w(TAG, "◂ EXIT: NetworkError code=${r.code} msg=${r.message}")
                    return retryLater(alarm, alarmMs)
                }
                is AppResult.Error        -> {
                    Log.w(TAG, "◂ EXIT: Error ${r.exception?.javaClass?.simpleName} msg=${r.message}")
                    return retryLater(alarm, alarmMs)
                }
            }
        }

        val diffMin = (alarmMs - System.currentTimeMillis()) / 60_000

        Log.i(TAG, "  condition=${weather.conditionType} votes=${weather.votes.map { it.sources to it.conditionType }} " +
                "diffMin=$diffMin rainMmh=${weather.rainMmh} snowMmh=${weather.snowMmh} " +
                "rainAdv=${alarm.rainAdvanceMin} snowAdv=${alarm.snowAdvanceMin} " +
                "rainSens=${alarm.rainSensitivity} snowSens=${alarm.snowSensitivity}")

        val (type, outcome) = WeatherCheckRules.decide(weather, alarm, diffMin)
        Log.i(TAG, "  outcome=$outcome isMoved=${alarm.isMoved}")

        // 같은 이름의 작업이 REPLACE 로 이 작업을 취소해도, DB 의 앞당김 상태와 실제 알람이
        // 어긋난 채로 끝나지 않도록 한 덩어리로 마친다.
        withContext(NonCancellable) { applyOutcome(alarm, alarmMs, type, outcome) }

        Log.i(TAG, "◂ EXIT success: normal completion")
        return Result.success()
    }

    private suspend fun applyOutcome(
        alarm: AlarmEntity,
        alarmMs: Long,
        type: WeatherConditionType,
        outcome: CheckOutcome
    ) {
        // 예보를 받아 오는 사이 사용자가 알람을 끄거나 바꿨으면 손대지 않는다.
        // (바꾼 쪽에서 이미 새로 예약했다. 여기서 옛 내용으로 다시 걸면 끈 알람이 울린다.)
        if (db.alarmDao().getAlarmById(alarm.id) != alarm) {
            Log.w(TAG, "  alarm changed while checking, leaving it alone")
            return
        }

        val advance = if (outcome == CheckOutcome.ADVANCED) {
            WeatherCheckRules.advanceMinutes(type, alarm)
        } else 0

        when {
            outcome == CheckOutcome.ADVANCED -> {
                Log.i(TAG, "  → ADVANCING alarm by $advance min, persisting isMoved=true")
                // movedReason 은 UI 에서 resource key 로 매핑되는 안정적 코드로 저장.
                // (conditionType.name = "RAIN"/"SNOW"). 이전엔 weather.description
                // 원문을 넣어서 "🧪 시뮬: 강우" 같은 내부 디버그 문구가 UI 에 노출되는
                // 버그가 있었음.
                val reasonCode = type.name
                db.alarmDao().setMoved(alarm.id, true, reasonCode)
                AlarmScheduler.schedule(context, alarm, advance, reasonCode,
                    scheduleWeatherCheck = false)
            }
            outcome == CheckOutcome.CLEAR && alarm.isMoved -> {
                Log.i(TAG, "  → restoring original time")
                db.alarmDao().setMoved(alarm.id, false, "")
                AlarmScheduler.schedule(context, alarm.copy(isMoved = false, movedReason = ""), 0,
                    scheduleWeatherCheck = false)
            }
            // 앞당겨 둔 결과가 이미 기록돼 있으므로 덮어쓰지 않는다.
            outcome == CheckOutcome.ALREADY_MOVED -> return
        }

        // 기록과 알림은 덤이다. 여기서 문제가 나도 위에서 맞춘 알람은 그대로여야 한다.
        runCatching {
            val record = CheckRecord(alarmMs, System.currentTimeMillis(), outcome, type, advance)
            WeatherCheckLog.save(context, alarm.id, record)
            WeatherCheckNotifier.createChannel(context)
            WeatherCheckNotifier.notifyResult(context, alarm.id, record)
        }.onFailure {
            Log.w(TAG, "check result not shown: ${it.javaClass.simpleName} ${it.message}")
        }
    }

    /**
     * 위치나 네트워크 때문에 확인하지 못했을 때.
     *
     * Result.retry() 를 쓰지 않는 이유: WorkManager 의 재시도는 급한 작업으로 돌지 않아
     * 도즈 중에는 다시 밀린다. 그래서 확인 알람을 새로 건다.
     */
    private fun retryLater(alarm: AlarmEntity, alarmMs: Long): Result {
        val nextMs = WeatherCheckRules.nextRetryMs(System.currentTimeMillis(), alarmMs, alarm)
        if (nextMs == null) {
            Log.w(TAG, "  no time left to retry, alarm keeps its original time")
            return Result.failure()
        }
        setCheckAlarm(context, alarm.id, nextMs)
        return Result.success()
    }

    /**
     * 디버그 전용 — 외부 API 호출 없이 가상의 날씨를 만들어 준다.
     * 사용자 민감도 임계값을 확실히 넘는 값으로 세팅해서 앞당김이 무조건 발동되도록 함.
     */
    private fun simulatedWeather(kind: String, cityName: String): WeatherSnapshot = when (kind.uppercase()) {
        "RAIN"  -> WeatherSnapshot(
            conditionType = WeatherConditionType.RAIN,
            description   = "🧪 시뮬: 강우",
            tempCelsius   = 12.0,
            cityName      = cityName,
            rainMmh       = 5.0f,   // "둔감" 임계값(3.0) 보다도 높게
            snowMmh       = null
        )
        "SNOW"  -> WeatherSnapshot(
            conditionType = WeatherConditionType.SNOW,
            description   = "🧪 시뮬: 강설",
            tempCelsius   = -2.0,
            cityName      = cityName,
            rainMmh       = null,
            snowMmh       = 12.0f   // "둔감" 임계값(10.0) 보다도 높게
        )
        else    -> WeatherSnapshot(
            conditionType = WeatherConditionType.CLEAR,
            description   = "🧪 시뮬: 맑음",
            tempCelsius   = 18.0,
            cityName      = cityName,
            rainMmh       = null,
            snowMmh       = null
        )
    }

    companion object {
        const val KEY_ALARM_ID = "alarm_id"

        private const val WORK_NAME_PREFIX = "weather_check_alarm_"

        /** 확인 알람이 어떤 이유로든 안 울렸을 때를 대비한 예비 작업의 지연. */
        private const val BACKUP_DELAY_MIN = 5L

        /**
         * 알람 [AlarmConstants.WEATHER_CHECK_BEFORE_MIN]분 전에 날씨 체크 1회 예약.
         *
         * 이미 그 시각이 지났으면 바로 확인한다. 아니면 확인 알람을 걸고, 5분 뒤로 WorkManager
         * 예비 작업도 하나 둔다. 확인 알람이 제때 울리면 [runNow] 가 같은 이름으로 예비 작업을
         * 대신하므로 보통은 한 번만 확인한다.
         */
        fun scheduleFor(
            context: Context,
            alarm: AlarmEntity,
            fromMs: Long = System.currentTimeMillis()
        ) {
            if (!alarm.isEnabled || !alarm.weatherTrigger) return

            // 반복 요일 반영 + fromMs 이후의 다음 알람 기준으로 체크 시각을 잡는다.
            val alarmMs = DateTimeUtils.nextAlarmTimeMs(alarm, fromMs = fromMs)
            val checkMs = alarmMs - TimeUnit.MINUTES.toMillis(AlarmConstants.WEATHER_CHECK_BEFORE_MIN)
            val delayMs = checkMs - System.currentTimeMillis()

            if (delayMs <= 0L) {
                cancelCheckAlarm(context, alarm.id)
                runNow(context, alarm.id)
                return
            }

            setCheckAlarm(context, alarm.id, checkMs)
            val backup = requestBuilder(alarm.id)
                .setInitialDelay(
                    delayMs + TimeUnit.MINUTES.toMillis(BACKUP_DELAY_MIN), TimeUnit.MILLISECONDS
                )
                .build()
            enqueue(context, alarm.id, backup)
        }

        /** 지금 바로 확인. 할당량이 남아 있으면 도즈·절전의 영향을 덜 받는 급한 작업으로 돈다. */
        fun runNow(context: Context, alarmId: Int): Operation = enqueue(
            context, alarmId,
            requestBuilder(alarmId)
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
        )

        /** 90분 안에 울릴 알람 중 아직 확인하지 못한 것을 지금 확인한다. 지역을 새로 정한 직후에 쓴다. */
        fun checkDueNow(context: Context) = context.sendBroadcast(checkIntent(context))

        fun cancelFor(context: Context, alarmId: Int) {
            WorkManager.getInstance(context).cancelUniqueWork(workName(alarmId))
            cancelCheckAlarm(context, alarmId)
            // 꺼지거나 바뀐 알람의 지난 결과가 알림이나 카드에 남지 않게 한다.
            WeatherCheckNotifier.cancel(context, alarmId)
            WeatherCheckLog.remove(context, alarmId)
        }

        private fun requestBuilder(alarmId: Int) =
            OneTimeWorkRequestBuilder<WeatherCheckWorker>()
                .setInputData(workDataOf(KEY_ALARM_ID to alarmId))
                .setBackoffCriteria(BackoffPolicy.LINEAR, AlarmConstants.WORKER_BACKOFF_MIN, TimeUnit.MINUTES)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )

        private fun enqueue(context: Context, alarmId: Int, request: OneTimeWorkRequest): Operation =
            WorkManager.getInstance(context).enqueueUniqueWork(
                workName(alarmId),
                ExistingWorkPolicy.REPLACE,
                request
            )

        /** 도즈 중에도 [atMs] 에 울리는 확인 알람. 사용자에게 보이거나 들리지 않는다. */
        private fun setCheckAlarm(context: Context, alarmId: Int, atMs: Long) {
            val alarmManager = context.getSystemService(AlarmManager::class.java)
            val pi = PendingIntent.getBroadcast(
                context, alarmId, checkIntent(context),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            try {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi)
            } catch (e: SecurityException) {
                // Android 12 에서 정확한 알람 권한을 끈 경우. 조금 늦어도 도즈 중에 울리기는 한다.
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi)
            }
        }

        private fun cancelCheckAlarm(context: Context, alarmId: Int) {
            val pi = PendingIntent.getBroadcast(
                context, alarmId, checkIntent(context),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            ) ?: return
            context.getSystemService(AlarmManager::class.java).cancel(pi)
            pi.cancel()
        }

        private fun checkIntent(context: Context) = Intent(context, WeatherCheckReceiver::class.java)

        private fun workName(alarmId: Int) = "$WORK_NAME_PREFIX$alarmId"
    }
}
