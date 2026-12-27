package com.devkorea1m.weatherwake

import android.app.Activity
import android.view.Menu

/** 출시 빌드에는 시험용 메뉴가 없다. 실제 내용은 src/debug 의 DebugMenu 에 있다. */
object DebugMenu {
    @Suppress("UNUSED_PARAMETER")
    fun addTo(menu: Menu, activity: Activity, onLocationChanged: () -> Unit) = Unit
}
