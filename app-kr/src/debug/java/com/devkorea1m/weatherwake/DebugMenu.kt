package com.devkorea1m.weatherwake

import android.app.Activity
import android.view.Menu
import android.widget.Toast
import com.devkorea1m.weatherwake.util.LatLon
import com.devkorea1m.weatherwake.util.LocationHelper
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * 시험용 메뉴: 테스트 좌표 주입. debug 빌드에만 들어간다.
 * 출시 빌드는 src/release 의 빈 DebugMenu 를 쓰므로 이 코드와 문구가 앱에 담기지 않는다.
 *
 * GPS 로 실제 이동하지 않고 나라별 날씨 공급자 선택과 경계 처리를 실기기에서 확인한다.
 */
object DebugMenu {

    fun addTo(menu: Menu, activity: Activity, onLocationChanged: () -> Unit) {
        menu.add(R.string.menu_debug_inject_coords).setOnMenuItemClickListener {
            showCoordInjector(activity, onLocationChanged); true
        }
    }

    // 이름 옆은 함께 물어볼 기관 (OWM 은 어디서나 부른다). 목록은 늘리기만 한다.
    private fun showCoordInjector(activity: Activity, onLocationChanged: () -> Unit) {
        val presets = listOf<Triple<String, Double, Double>>(
            Triple("Seoul → KMA", 37.5665, 126.978),
            Triple("Dokdo → KMA", 37.2414, 131.8669),
            Triple("Haeundae sea → KMA (실황 -999)", 35.05, 129.25),
            Triple("Baengnyeong → KMA (OWM 지명은 북한)", 37.9667, 124.7167),
            Triple("Tsushima → OWM", 34.2, 129.2875),
            Triple("Fukuoka → OWM", 33.5904, 130.4017),
            Triple("Oita → OWM", 33.2382, 131.6126),
            Triple("San Francisco → NWS", 37.7749, -122.4194),
            Triple("Juneau → NWS", 58.3019, -134.4197),
            Triple("Detroit → NWS", 42.3314, -83.0458),
            Triple("Windsor → NWS", 42.3149, -83.0364),
            Triple("Niagara Falls ON → NWS", 43.0896, -79.0849),
            Triple("Vancouver", 49.2827, -123.1207),
            Triple("Toronto", 43.6532, -79.3832),
            Triple("Whitehorse", 60.7212, -135.0568),
            Triple("Monterrey → OWM", 25.6866, -100.3161),
            Triple("Tijuana → OWM + NWS", 32.5149, -117.0382),
            Triple("Hong Kong → OWM", 22.3193, 114.1694),
        )

        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.debug_inject_coords_title)
            .setItems(presets.map { it.first }.toTypedArray()) { _, idx ->
                val (label, lat, lon) = presets[idx]
                // GPS 자동 감지를 꺼야 저장한 좌표가 쓰인다.
                LocationHelper.setUseGps(activity, false)
                LocationHelper.saveLocation(activity, LatLon(lat, lon, label))
                Toast.makeText(
                    activity,
                    activity.getString(R.string.debug_inject_coords_applied, label),
                    Toast.LENGTH_LONG
                ).show()
                onLocationChanged()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
