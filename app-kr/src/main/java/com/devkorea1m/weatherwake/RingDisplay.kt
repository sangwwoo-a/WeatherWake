package com.devkorea1m.weatherwake

import com.devkorea1m.weatherwake.worker.CheckOutcome
import com.devkorea1m.weatherwake.worker.CheckRecord
import com.devkorea1m.weatherwake.worker.MovedTime
import kotlin.math.abs

/** 알람 화면 위쪽에 그리는 그림. */
enum class RingPicture { UMBRELLA, SNOWFLAKE, SUN, ALARM_CLOCK }

/**
 * 알람 화면에 무엇을 보여 줄지.
 *
 * @param moved       앞당김 선에 쓸 시각. 확실하지 않으면 null (틀린 시각을 보여 주지 않는다)
 * @param onTimeClear 비·눈 예보가 없다고 확인했고 원래 시각에 울렸는지
 */
data class RingDisplay(val picture: RingPicture, val moved: MovedTime?, val onTimeClear: Boolean) {

    companion object {
        /** 기록과 실제로 울린 때가 이만큼까지 달라도 같은 울림으로 본다. "5분 더" 보다 짧아야 한다. */
        private const val SAME_RING_MS = 4 * 60_000L

        /** @param startedAtMs 울리기 시작한 때. 화면을 늦게 열거나 돌려도 바뀌지 않는다. */
        fun of(isMoved: Boolean, movedReason: String, record: CheckRecord?, startedAtMs: Long): RingDisplay {
            fun isAt(ms: Long) = abs(startedAtMs - ms) < SAME_RING_MS

            if (isMoved) {
                val picture = when (movedReason) {
                    "RAIN" -> RingPicture.UMBRELLA
                    "SNOW" -> RingPicture.SNOWFLAKE
                    else   -> RingPicture.ALARM_CLOCK
                }
                return RingDisplay(picture, record?.movedTime()?.takeIf { isAt(it.ringMs) }, onTimeClear = false)
            }
            val clear = record?.outcome == CheckOutcome.CLEAR && isAt(record.alarmMs)
            return RingDisplay(if (clear) RingPicture.SUN else RingPicture.ALARM_CLOCK, null, clear)
        }
    }
}
