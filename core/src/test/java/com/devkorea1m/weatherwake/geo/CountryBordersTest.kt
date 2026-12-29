package com.devkorea1m.weatherwake.geo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CountryBordersTest {

    private val borders = CountryBorders.bundled

    private fun near(lat: Double, lon: Double) = borders.countriesNear(lat, lon)

    private fun assertOnly(country: String, vararg places: Triple<String, Double, Double>) {
        val wrong = places.map { (name, lat, lon) -> name to near(lat, lon) }.filter { it.second != listOf(country) }
        assertTrue("$country 하나여야 하는데 $wrong", wrong.isEmpty())
    }

    @Test fun `한국의 도시와 해안과 섬은 한국만 나온다`() = assertOnly(
        "KR",
        Triple("서울", 37.5665, 126.9780),
        Triple("인천", 37.4563, 126.7052),
        Triple("부산 해운대", 35.1587, 129.1604),
        Triple("해운대 앞바다", 35.05, 129.25),
        Triple("거제", 34.8806, 128.6211),
        Triple("거제 홍도", 34.53, 128.73),
        Triple("울산 간절곶", 35.3594, 129.3606),
        Triple("포항 호미곶", 36.0769, 129.5669),
        Triple("호미곶 앞바다", 36.08, 129.72),
        Triple("제주", 33.4996, 126.5312),
        Triple("마라도", 33.1172, 126.2683),
        Triple("가거도", 34.07, 125.11),
        Triple("울릉도", 37.4845, 130.9057),
        Triple("독도", 37.2414, 131.8669),
        Triple("강원 고성", 38.3806, 128.4678),
    )

    @Test fun `북한과 가까운 곳은 한국이 맨 앞이고 다른 후보는 북한뿐이다`() {
        val places = listOf(
            Triple("백령도", 37.9667, 124.7167),
            Triple("연평도", 37.6667, 125.7000),
            Triple("파주", 37.7599, 126.7802),
            Triple("파주 임진각", 37.8895, 126.7400),
            Triple("고성 통일전망대", 38.5867, 128.3750),
        )
        for ((name, lat, lon) in places) {
            val found = near(lat, lon)
            assertEquals("$name $found", "KR", found.first())
            assertTrue("$name $found", (found - setOf("KR", "KP")).isEmpty())
        }
    }

    @Test fun `대마도와 후쿠오카는 일본만 나온다`() = assertOnly(
        "JP",
        Triple("대마도 이즈하라", 34.2000, 129.2875),
        Triple("대마도 북쪽 끝", 34.69, 129.44),
        Triple("후쿠오카", 33.5904, 130.4017),
        Triple("오이타", 33.2382, 131.6126),
    )

    @Test fun `국경 도시는 두 나라가 나오고 그 자리의 나라가 맨 앞이다`() {
        assertEquals(listOf("CA", "US"), near(43.0896, -79.0849))   // 나이아가라 캐나다 쪽
        assertEquals(listOf("US", "CA"), near(43.0962, -79.0377))   // 나이아가라 미국 쪽
        assertEquals(listOf("CA", "US"), near(42.3149, -83.0364))   // 윈저
        assertEquals(listOf("US", "CA"), near(42.3314, -83.0458))   // 디트로이트
    }

    @Test fun `국경에서 먼 캐나다와 미국 도시는 하나만 나온다`() {
        assertOnly(
            "CA",
            Triple("밴쿠버", 49.2827, -123.1207),
            Triple("토론토", 43.6532, -79.3832),
            Triple("몬트리올", 45.5019, -73.5674),
            Triple("핼리팩스", 44.6488, -63.5752),
            Triple("세인트존스", 47.5615, -52.7126),
            Triple("화이트호스", 60.7212, -135.0568),
        )
        assertOnly(
            "US",
            Triple("샌프란시스코", 37.7749, -122.4194),
            Triple("주노", 58.3019, -134.4197),
            Triple("앵커리지", 61.2181, -149.9003),
            Triple("호놀룰루", 21.3069, -157.8583),
            Triple("키웨스트", 24.5551, -81.7800),
            Triple("산후안", 18.4655, -66.1057),
        )
    }

    @Test fun `날짜 변경선 양쪽을 모두 본다`() {
        // 알류샨 열도 서쪽 끝은 동경에 있다
        assertEquals("US", near(52.9, 172.9).first())
        assertEquals("FJ", near(-16.8, 179.99).first())
        assertEquals("FJ", near(-16.8, -179.99).first())
    }

    @Test fun `아는 나라가 없는 먼바다는 빈 목록`() = assertEquals(emptyList<String>(), near(0.0, -140.0))

    @Test fun `속령은 소속 나라로 바꾼다`() {
        assertEquals("US", borders.sovereignOf("PR"))
        assertEquals("KR", borders.sovereignOf("KR"))
        assertEquals("??", borders.sovereignOf("??"))
    }

    @Test fun `한 번 찾는 데 오래 걸리지 않는다`() {
        val start = System.nanoTime()
        repeat(200) { near(43.0896, -79.0849) }
        val eachMs = (System.nanoTime() - start) / 200 / 1e6
        assertTrue("한 번에 ${eachMs}ms", eachMs < 50)
    }
}
