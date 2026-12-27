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

    // PR #25 에서 다룬 회귀 케이스: KR 경계(큐슈), US 경계(캐나다·멕시코), 정상 케이스, 기타(홍콩)
    private fun showCoordInjector(activity: Activity, onLocationChanged: () -> Unit) {
        val presets = listOf<Triple<String, Double, Double>>(
            // 정상 케이스 — 기존 동작 회귀 확인용
            Triple("🇰🇷 Seoul (KR 본토)",         37.5665, 126.9780),
            Triple("🇰🇷 Dokdo (독도·울릉박스)",   37.2414, 131.8669),
            Triple("🇺🇸 San Francisco (US)",     37.7749, -122.4194),
            Triple("🇺🇸 Juneau (AK 판핸들)",     58.3019, -134.4197),

            // PR #25 수정 대상 — OTHER 로 분류돼야 함
            Triple("🇯🇵 Oita (큐슈 — OTHER)",    33.2382, 131.6126),
            Triple("🇯🇵 Fukuoka (큐슈 — OTHER)", 33.5904, 130.4017),
            Triple("🇨🇦 Vancouver (US→OTHER)",   49.2827, -123.1207),
            Triple("🇨🇦 Whitehorse (AK→OTHER)",  60.7212, -135.0568),
            Triple("🇲🇽 Monterrey (US→OTHER)",   25.6866, -100.3161),

            // bbox 한계 — 여전히 US/KR 안에 남지만 NWS 404 + OWM 폴백으로 커버
            Triple("🇨🇦 Toronto (bbox 한계)",    43.6532, -79.3832),
            Triple("🇲🇽 Tijuana (bbox 한계)",    32.5149, -117.0382),

            // OTHER 단독 경로 — OWM 전용
            Triple("🇭🇰 Hong Kong (OTHER)",      22.3193, 114.1694),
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
