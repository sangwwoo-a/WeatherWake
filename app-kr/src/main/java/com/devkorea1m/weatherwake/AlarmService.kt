package com.devkorea1m.weatherwake

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import androidx.core.app.NotificationCompat
import com.devkorea1m.weatherwake.core.R as CoreR
import com.devkorea1m.weatherwake.data.db.AppDatabase
import com.devkorea1m.weatherwake.data.model.AlarmEntity
import com.devkorea1m.weatherwake.review.InAppReviewPrompt
import com.devkorea1m.weatherwake.util.AlarmScheduler
import com.devkorea1m.weatherwake.util.ArmedAlarm
import com.devkorea1m.weatherwake.util.ArmedAlarms
import com.devkorea1m.weatherwake.worker.CheckOutcome
import com.devkorea1m.weatherwake.worker.WeatherCheckLog
import com.devkorea1m.weatherwake.worker.WeatherCheckNotifier
import java.util.Calendar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

/**
 * 알람이 울릴 때 실행되는 Foreground Service.
 *
 * AlarmReceiver → AlarmService (표준 Android 경로)
 *
 * 이 서비스가 소리 + 진동 + full-screen intent 알림을 모두 담당한다.
 * fullScreenIntent 가 AlarmRingActivity 를 잠금화면 위에 자동으로 띄우고,
 * Android 14+ 권한이 없어 HUN 으로 다운그레이드되더라도 서비스 자체는 계속 돌면서
 * 소리/진동을 유지한다.
 *
 * 알림 액션 버튼(끄기 / 5분 더)은 AlarmActionReceiver → AlarmService(ACTION)로 처리.
 */
class AlarmService : Service() {

    private var ringtone: Ringtone? = null
    private var vibrator: Vibrator? = null
    private var currentAlarmId    = -1
    private var currentRepeatDays = -1   // 0 = 반복 없음 (1회성)
    private var currentSoundUri   = ""   // 스누즈 시 동일 음원 재사용

    /**
     * PARTIAL_WAKE_LOCK : 알람 재생 중 CPU를 깨어있게 유지.
     * 화면을 켜는 것은 fullScreenIntent + AlarmRingActivity.setTurnScreenOn 담당.
     */
    @Suppress("DEPRECATION")
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISMISS -> {
                // 혹시라도 서비스가 신규 시작된 경우 startForeground를 먼저 호출해야
                // ForegroundServiceDidNotStartInTimeException 방지 가능.
                // (정상 흐름은 AlarmActionReceiver/AlarmRingActivity 모두 startService() 사용)
                if (ringtone == null) ensureForeground()
                dismissAlarm(intent)
                return START_NOT_STICKY
            }
            ACTION_SNOOZE  -> {
                if (ringtone == null) ensureForeground()
                snoozeAlarm(intent)
                return START_NOT_STICKY
            }
        }

        // 다른 알람이 울리는 중이면 그 알람은 여기서 끝난다. 소리를 멈추지 않고 새로 틀면
        // 앞 소리를 멈출 방법이 없어 "끄기" 를 눌러도 계속 울린다.
        val newAlarmId = intent?.getIntExtra(AlarmScheduler.EXTRA_ALARM_ID, -1) ?: -1
        stopSound()
        if (RingingAlarm.current != null && currentAlarmId != newAlarmId && currentRepeatDays == 0) {
            turnOffOneTimeAlarm(currentAlarmId)
        }

        // 최초 알람 시작
        currentAlarmId    = newAlarmId
        currentRepeatDays = intent?.getIntExtra(AlarmScheduler.EXTRA_REPEAT_DAYS, -1) ?: -1
        currentSoundUri   = intent?.getStringExtra(AlarmScheduler.EXTRA_SOUND_URI) ?: ""
        val isMoved       = intent?.getBooleanExtra(AlarmScheduler.EXTRA_IS_MOVED, false) ?: false
        val movedReason   = intent?.getStringExtra(AlarmScheduler.EXTRA_MOVED_REASON) ?: ""

        // 날씨 때문에 앞당겨져 실제로 울린 알람 — 리뷰를 언제 물어볼지 셀 때 쓴다.
        if (isMoved && flags and START_FLAG_REDELIVERY == 0) runCatching { InAppReviewPrompt(this).recordBoostedWake() }

        val ringing = RingingAlarm(currentAlarmId, isMoved, movedReason)
        RingingAlarm.current = ringing
        startForegroundWithNotification(ringing)
        runCatching { playVibration() }
        runCatching { raiseMutedVolume() }
        playSound(currentSoundUri)
        // 같은 내용이 알람 화면에 나오므로 새벽에 남긴 "날씨 확인 결과" 알림은 지운다.
        runCatching { WeatherCheckNotifier.cancel(this, currentAlarmId) }
        // AlarmRingActivity 실행은 startForegroundWithNotification()의 fullScreenIntent가 담당.
        // startActivity()를 별도로 호출하면 fullScreenIntent와 경합해 화면이 두 번 표시되는 버그 발생.
        // 알림이 꺼져 있으면 fullScreenIntent 도 없으므로 그때만 직접 연다. 앱을 보고 있지 않으면
        // 시스템이 막을 수 있고, 그 경우에는 앱을 열 때 RingScreenOpener 가 연다.
        if (!RingingAlarm.notificationVisible(this)) {
            runCatching { startActivity(ringing.screenIntent(this)) }
        }

        // 울리는 중에 메모리가 모자라 앱이 죽으면, 시스템이 같은 알람으로 다시 시작해 이어서 울린다.
        // 끄거나 "5분 더" 를 누르면 stopSelf 로 끝나 다시 시작하지 않는다.
        return START_REDELIVER_INTENT
    }

    // ─── 알림 생성 ────────────────────────────────────────────────────

    /**
     * 안드로이드 15 부터 휴대폰이 켜진 직후에는 mediaPlayback 서비스를 시작할 수 없어 앱이 죽었다.
     * 정확한 알람 권한이 있는 앱에 허용된 systemExempted 로 다시 시도한다.
     * 둘 다 막혀도 예외로 앱이 죽지 않게 해서, 시스템이 멈출 때까지라도 울린다.
     */
    private fun goForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification)
            return
        }
        val types = buildList {
            add(ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) add(ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
        }
        for (type in types) {
            try {
                startForeground(NOTIFICATION_ID, notification, type)
                return
            } catch (e: Exception) {
                Log.e("AlarmService", "foreground type $type refused", e)
            }
        }
        runCatching { getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification) }
    }

    private fun startForegroundWithNotification(ringing: RingingAlarm) {
        val (alarmId, isMoved, movedReason) = ringing
        // ── WakeLock 획득: CPU 유지 ──────────────────────────────────────
        // 화면을 켜는 것은 fullScreenIntent + AlarmRingActivity 담당.
        // 여기서는 알람이 울리는 동안 CPU가 sleep으로 빠지지 않도록 유지한다.
        @Suppress("DEPRECATION")
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock?.takeIf { it.isHeld }?.release()
        @Suppress("DEPRECATION")
        wakeLock = pm.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "WeatherWake:AlarmWakeLock"
        ).also { it.acquire(10 * 60 * 1000L) } // 최대 10분 (dismiss/snooze 시 명시적 해제)

        // movedReason 은 "RAIN"/"SNOW" 코드라서 그대로 쓰면 알림에 영어 코드가 보인다. 문구로 바꿔 쓴다.
        val contentText = if (isMoved && movedReason.isNotEmpty()) {
            when (movedReason) {
                "RAIN" -> getString(R.string.message_woke_earlier_rain)
                "SNOW" -> getString(R.string.message_woke_earlier_snow)
                else   -> getString(R.string.message_woke_earlier, movedReason)
            }
        } else if (checkedClear(alarmId)) {
            getString(R.string.message_woke_on_time_clear)
        } else {
            getString(R.string.notification_alarm_ringing)
        }

        // 알람 화면으로 이동하는 PendingIntent (알림 터치 시)
        val ringPi = PendingIntent.getActivity(
            this, alarmId,
            ringing.screenIntent(this),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // 끄기 액션 PendingIntent
        val dismissPi = PendingIntent.getBroadcast(
            this, alarmId + 10000,
            Intent(this, AlarmActionReceiver::class.java).apply {
                action = ACTION_DISMISS
                putExtra(EXTRA_ALARM_ID_ACTION, alarmId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // 5분 더 액션 PendingIntent
        val snoozePi = PendingIntent.getBroadcast(
            this, alarmId + 20000,
            Intent(this, AlarmActionReceiver::class.java).apply {
                action = ACTION_SNOOZE
                putExtra(EXTRA_ALARM_ID_ACTION, alarmId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, WeatherWakeApp.CHANNEL_ALARM)
            .setSmallIcon(CoreR.drawable.ic_stat_weatherwake)
            .setContentTitle("WeatherWake ⏰")
            .setContentText(contentText)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setFullScreenIntent(ringPi, true)
            .setContentIntent(ringPi)
            .setOngoing(true)
            .setAutoCancel(false)
            // setSilent(true) 는 제거 — SILENT 플래그가 붙으면 fullScreenIntent 발동이
            // 억제되는 기기가 있음. 채널이 이미 setSound(null)/enableVibration(false) 이므로
            // 알림 자체는 무음이고, 소리/진동은 이 Service 가 직접 재생한다.
            .addAction(0, getString(R.string.action_snooze_5min), snoozePi)
            .addAction(0, getString(R.string.action_dismiss), dismissPi)
            .build()

        goForeground(notification)

        // 알람 UI 는 위 notification 의 fullScreenIntent 가 담당한다.
        // Android 14+ USE_FULL_SCREEN_INTENT 권한이 없으면 HUN 으로 다운그레이드되지만,
        // 서비스는 계속 돌면서 소리/진동을 유지하므로 사용자는 알람을 놓치지 않는다.
    }

    /** 이번 알람을 두고 날씨를 확인했고 비·눈 예보가 없었는지. 기록을 못 읽어도 알람은 울려야 한다. */
    private fun checkedClear(alarmId: Int): Boolean = runCatching {
        WeatherCheckLog.forRing(this, alarmId)?.outcome == CheckOutcome.CLEAR
    }.getOrDefault(false)

    // ─── 방어적 foreground 보장 ──────────────────────────────────────

    /**
     * DISMISS/SNOOZE 가 신규 서비스 시작으로 들어왔을 때 (예: 이전 서비스가 이미 종료된 상태)
     * startForeground()를 한 번 호출해 5초 제한을 충족시킨다.
     * 이후 dismissAlarm()/snoozeAlarm() 내부에서 stopForeground()가 호출된다.
     */
    private fun ensureForeground() {
        val silentNotification = NotificationCompat.Builder(this, WeatherWakeApp.CHANNEL_ALARM)
            .setSmallIcon(CoreR.drawable.ic_stat_weatherwake)
            .setContentTitle("WeatherWake")
            .setContentText(getString(R.string.notification_alarm_ending))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setSilent(true)
            .build()
        goForeground(silentNotification)
    }

    // ─── 소리 / 진동 ─────────────────────────────────────────────────

    /**
     * 고른 소리를 튼다. 파일이 지워졌거나 휴대폰 알람음이 "없음" 이면 다음 소리로 넘어간다.
     * 소리 없는 알람이 되지 않게 하는 것이 먼저다.
     */
    private fun playSound(soundUri: String) {
        ringtone = sequenceOf(
            soundUri.takeIf { it.isNotBlank() }?.let(Uri::parse),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
            runCatching { RingtoneManager.getValidRingtoneUri(this) }.getOrNull()
        ).filterNotNull().firstNotNullOfOrNull(::startRingtone)
        soundHandler.postDelayed(keepPlaying, SOUND_CHECK_MS)
    }

    /** 소리가 실제로 나기 시작했을 때만 돌려준다. */
    private fun startRingtone(uri: Uri): Ringtone? = runCatching {
        val sound = RingtoneManager.getRingtone(this, uri) ?: return null
        sound.audioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) sound.isLooping = true
        sound.play()
        if (sound.isPlaying) sound else null.also { sound.stop() }
    }.getOrNull()

    /** 알람 음량이 0 이면 절반으로 올린다. 방해 금지 설정에 따라 시스템이 거부할 수 있다. */
    private fun raiseMutedVolume() {
        val audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        if (audioManager.getStreamVolume(AudioManager.STREAM_ALARM) == 0) {
            audioManager.setStreamVolume(
                AudioManager.STREAM_ALARM,
                audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM) / 2,
                0
            )
        }
    }

    /**
     * 끌 때까지 소리가 나는지 계속 보고, 멈춰 있으면 다시 튼다. 안드로이드 8 에는 반복 재생이 없고,
     * 방해 금지로 알람까지 막혀 있으면 소리가 시작되지 않으므로 막힌 것이 풀렸을 때 울리게 한다.
     */
    private val soundHandler = Handler(Looper.getMainLooper())
    private val keepPlaying = object : Runnable {
        override fun run() {
            if (runCatching { ringtone?.isPlaying }.getOrNull() == true) {
                soundHandler.postDelayed(this, SOUND_CHECK_MS)
            } else {
                playSound(currentSoundUri)   // 다음 확인도 여기서 다시 건다
            }
        }
    }

    private fun stopSound() {
        soundHandler.removeCallbacks(keepPlaying)
        runCatching { ringtone?.stop() }
        ringtone = null
    }

    @Suppress("DEPRECATION")
    private fun playVibration() {
        vibrator = getSystemService(VIBRATOR_SERVICE) as? Vibrator
        vibrator?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 800, 400), 0))
    }

    // ─── 끄기 / 스누즈 ───────────────────────────────────────────────

    private fun dismissAlarm(intent: Intent? = null) {
        RingingAlarm.current = null
        // 실제로 울리던 알람을 "끄기" 로 끝낸 날만 센다 (리뷰를 언제 물어볼지에 쓴다).
        if (currentAlarmId != -1) runCatching { InAppReviewPrompt(this).recordWakeDay() }

        stopSound()
        vibrator?.cancel()
        wakeLock?.takeIf { it.isHeld }?.release()

        // AlarmRingActivity 종료 브로드캐스트.
        // RECEIVER_NOT_EXPORTED receiver 는 package 지정 없는 implicit broadcast 를 못 받으므로
        // setPackage 로 명시 targeting 해야 한다.
        sendBroadcast(Intent(ACTION_FINISH_RING).setPackage(packageName))

        // 1회성 알람 자동 비활성화.
        // 서비스가 중간에 죽었다가 DISMISS 인텐트로 재시작된 경우 currentAlarmId/currentRepeatDays 가
        // 초기값으로 돌아가 있으므로, 인텐트의 EXTRA_ALARM_ID_ACTION 으로 보조 조회 후 DB 에서 직접 확인한다.
        val fallbackId = intent?.getIntExtra(EXTRA_ALARM_ID_ACTION, -1) ?: -1
        val idForCheck = if (currentAlarmId != -1) currentAlarmId else fallbackId
        if (idForCheck != -1) turnOffOneTimeAlarm(idForCheck)

        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** 한 번짜리 알람이면 끈다. 반복 알람은 그대로 둔다. */
    private fun turnOffOneTimeAlarm(alarmId: Int) {
        // 재부팅 뒤 잠긴 동안에는 DB 를 못 연다. 울린 기록이 남아 있어 잠금을 풀면 AlarmRestorer 가 끈다.
        if (!ArmedAlarms.isUnlocked(this)) return
        // runBlocking 으로 DB 업데이트 완료 후 stopSelf() 호출해야 프로세스 종료 경쟁에서 누락되지 않는다.
        runCatching {
            runBlocking(Dispatchers.IO) {
                val dao = AppDatabase.getInstance(applicationContext).alarmDao()
                if (dao.getAlarmById(alarmId)?.repeatDays == 0) {
                    dao.setEnabled(alarmId, false)
                    // 혹시 내일로 다시 걸린 예약이 있어도 울리지 않게 한다.
                    AlarmScheduler.cancel(applicationContext, alarmId)
                }
            }
        }.onFailure { Log.e("AlarmService", "one-time alarm not turned off", it) }
    }

    private fun snoozeAlarm(intent: Intent) {
        RingingAlarm.current = null
        val alarmId = intent.getIntExtra(EXTRA_ALARM_ID_ACTION, currentAlarmId)
        stopSound()
        vibrator?.cancel()
        wakeLock?.takeIf { it.isHeld }?.release()

        // 5분 후 알람 재등록 — 사용자가 선택한 원본 알람음을 그대로 유지
        val snoozeMs = System.currentTimeMillis() + SNOOZE_DURATION_MS
        // 서비스가 죽었다 다시 살아난 경우 값이 비어 있다. 그때는 DB 에서 읽는다.
        val alarm = if (currentRepeatDays != -1) {
            AlarmEntity(id = alarmId, hour = 0, minute = 0, repeatDays = currentRepeatDays, soundUri = currentSoundUri)
        } else runCatching {
            runBlocking(Dispatchers.IO) { AppDatabase.getInstance(applicationContext).alarmDao().getAlarmById(alarmId) }
        }.getOrNull() ?: AlarmEntity(id = alarmId, hour = 0, minute = 0)
        AlarmScheduler.arm(this, ArmedAlarm(alarm, ringMs = snoozeMs, originalMs = snoozeMs, snooze = true))

        sendBroadcast(Intent(ACTION_FINISH_RING).setPackage(packageName))
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        RingingAlarm.current = null
        stopSound()
        vibrator?.cancel()
        wakeLock?.takeIf { it.isHeld }?.release()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val SOUND_CHECK_MS = 1_000L
        const val NOTIFICATION_ID       = 1001
        const val ACTION_DISMISS        = "com.devkorea1m.weatherwake.ACTION_DISMISS"
        const val ACTION_SNOOZE         = "com.devkorea1m.weatherwake.ACTION_SNOOZE"
        const val ACTION_FINISH_RING    = "com.devkorea1m.weatherwake.ACTION_FINISH_RING"
        const val EXTRA_ALARM_ID_ACTION = "alarm_id_action"
        private const val SNOOZE_DURATION_MS = 5 * 60 * 1000L  // 5분
    }
}
