package com.devkorea1m.weatherwake

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RingingAlarmTest {

    private fun open(ringing: Boolean = true, notificationVisible: Boolean = false, onRingScreen: Boolean = false) =
        RingingAlarm.shouldOpenScreen(ringing, notificationVisible, onRingScreen)

    @Test fun `알림이 꺼진 채 울리는 중에 앱을 열면 알람 화면을 연다`() = assertTrue(open())

    @Test fun `알림이 보이면 시스템이 띄우므로 열지 않는다`() = assertFalse(open(notificationVisible = true))

    @Test fun `울리지 않거나 이미 알람 화면이면 열지 않는다`() {
        assertFalse(open(ringing = false))
        assertFalse(open(onRingScreen = true))
    }
}
