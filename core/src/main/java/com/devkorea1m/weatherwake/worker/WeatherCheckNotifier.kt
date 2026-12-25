package com.devkorea1m.weatherwake.worker

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.text.format.DateFormat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.devkorea1m.weatherwake.core.R
import com.devkorea1m.weatherwake.data.model.WeatherConditionType
import com.devkorea1m.weatherwake.runtime.WeatherWakeRuntime
import java.util.Date

/**
 * 날씨를 확인한 결과를 소리 없는 알림으로 남긴다.
 *
 * 확인은 알람 90분 전, 대개 사용자가 자는 시간에 돈다. 그래서 채널 중요도를 LOW 로 두어
 * 소리·진동·팝업이 절대 나오지 않게 한다. 알람이 울리면 [cancel] 로 지운다
 * (같은 내용이 알람 화면과 알람 카드에 나온다). 채널은 사용자가 시스템 설정에서 끌 수 있다.
 */
object WeatherCheckNotifier {

    const val CHANNEL_ID = "weather_check"

    /** API 30 이하에서 확인이 도는 몇 초 동안만 뜨는 알림 ID (AlarmService 는 1001 을 쓴다). */
    const val PROGRESS_NOTIFICATION_ID = 1002

    private const val TAG_RESULT = "weather_check_result"
    private const val CONTENT_REQUEST_CODE = 70000

    fun createChannel(context: Context) {
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.weather_check_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.weather_check_channel_desc)
            enableVibration(false)
            setSound(null, null)
            setShowBadge(false)
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    /** areNotificationsEnabled 로 권한을 먼저 확인하므로 MissingPermission 은 해당 없음. */
    @SuppressLint("MissingPermission")
    fun notifyResult(context: Context, alarmId: Int, record: CheckRecord) {
        val nm = NotificationManagerCompat.from(context)
        if (!nm.areNotificationsEnabled()) return

        val originalTime = formatTime(context, record.alarmMs)
        val ringMs       = record.alarmMs - record.advanceMin * 60_000L
        val isSnow       = record.weather == WeatherConditionType.SNOW

        val title: String
        val text: String
        when (record.outcome) {
            CheckOutcome.CLEAR -> {
                title = context.getString(R.string.weather_check_title_clear)
                text  = context.getString(R.string.weather_check_text_clear, originalTime)
            }
            CheckOutcome.ADVANCED -> {
                title = context.getString(
                    if (isSnow) R.string.weather_check_title_advanced_snow
                    else        R.string.weather_check_title_advanced_rain,
                    record.advanceMin
                )
                text  = context.getString(
                    R.string.weather_check_text_advanced, originalTime, formatTime(context, ringMs)
                )
            }
            CheckOutcome.BELOW_THRESHOLD -> {
                title = context.getString(
                    if (isSnow) R.string.weather_check_title_light_snow
                    else        R.string.weather_check_title_light_rain
                )
                text  = context.getString(R.string.weather_check_text_below_threshold, originalTime)
            }
            CheckOutcome.ADVANCE_OFF -> {
                title = forecastTitle(context, isSnow)
                text  = context.getString(R.string.weather_check_text_advance_off, originalTime)
            }
            CheckOutcome.TOO_LATE -> {
                title = forecastTitle(context, isSnow)
                text  = context.getString(R.string.weather_check_text_too_late, originalTime)
            }
            CheckOutcome.ALREADY_MOVED -> return
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_weatherwake)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setContentIntent(openAppIntent(context))
            .setAutoCancel(true)
            // 알람이 울리면 지우지만, 혹시 그 경로를 못 타도 지난 알림이 남지 않게 한다.
            .setTimeoutAfter((ringMs - System.currentTimeMillis()).coerceAtLeast(0L) + 60_000L)
            .build()

        nm.notify(TAG_RESULT, alarmId, notification)
    }

    fun cancel(context: Context, alarmId: Int) {
        NotificationManagerCompat.from(context).cancel(TAG_RESULT, alarmId)
    }

    /** API 30 이하에서 WorkManager 가 급한 작업을 포그라운드 서비스로 돌릴 때 필요한 알림. */
    fun progressNotification(context: Context): Notification =
        NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_weatherwake)
            .setContentTitle(context.getString(R.string.weather_check_in_progress))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .build()

    private fun forecastTitle(context: Context, isSnow: Boolean) = context.getString(
        if (isSnow) R.string.weather_check_title_snow else R.string.weather_check_title_rain
    )

    private fun formatTime(context: Context, ms: Long): String =
        DateFormat.getTimeFormat(context).format(Date(ms))

    private fun openAppIntent(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        CONTENT_REQUEST_CODE,
        Intent(context, WeatherWakeRuntime.mainActivityClass),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
}
