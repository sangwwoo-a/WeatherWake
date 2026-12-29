package com.devkorea1m.weatherwake.geo

import java.io.DataInputStream
import java.io.InputStream
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

/** 좌표 둘레의 나라를 찾는다. 나라는 ISO 3166-1 두 글자 코드로 나타낸다. */
interface CountryFinder {

    /**
     * 이 좌표가 있을 수 있는 나라 모두. 좌표가 놓인 나라가 맨 앞에 온다.
     * 가까이에 아는 나라가 없으면 빈 목록.
     */
    fun countriesNear(lat: Double, lon: Double): List<String>

    /** 속령 코드 → 소속 나라 (PR → US). 모르는 코드는 그대로 돌려준다. */
    fun sovereignOf(code: String): String
}

/**
 * 앱에 든 국경 자료로 나라를 가린다. 네트워크를 쓰지 않는다.
 *
 * 앱은 대략적인 위치만 받는다. 실제 자리에서 몇 km 떨어진 좌표가 오기 때문에 점 하나로
 * 나라를 정하지 않고, 둘레 [BOX_KM] 상자에 닿는 나라를 모두 후보로 돌려준다.
 *
 * 자료의 바다 쪽 경계는 육지보다 거칠다. 그래서 상자에 아무 나라도 없으면 [WIDE_BOX_KM]
 * 상자로 한 번 더 찾는다.
 *
 * 자료: @rapideditor/country-coder 6.0.0 (ISC). 만드는 법은 tools/borders/convert.js.
 */
class CountryBorders internal constructor(input: InputStream) : CountryFinder {

    /** 좌표는 1e-5 도 단위 정수. 고리마다 [경도, 위도, 경도, 위도, …] */
    private class Area(val code: String, val country: String, val rings: List<IntArray>) {
        val minX = rings.minOf { r -> r.minAt(0) }
        val maxX = rings.maxOf { r -> r.maxAt(0) }
        val minY = rings.minOf { r -> r.minAt(1) }
        val maxY = rings.maxOf { r -> r.maxAt(1) }

        private fun IntArray.minAt(start: Int) = (start until size step 2).minOf { this[it] }
        private fun IntArray.maxAt(start: Int) = (start until size step 2).maxOf { this[it] }
    }

    private class Box(val x0: Double, val y0: Double, val x1: Double, val y1: Double)

    private val areas: List<Area> = DataInputStream(input.buffered()).use { data ->
        List(data.varint()) {
            val code = data.code()
            val country = data.code()
            Area(code, country, List(data.varint()) { data.ring() })
        }
    }

    private val sovereigns = areas.associate { it.code to it.country }

    override fun sovereignOf(code: String): String = sovereigns[code] ?: code

    override fun countriesNear(lat: Double, lon: Double): List<String> =
        countriesInBox(lat, lon, BOX_KM).ifEmpty { countriesInBox(lat, lon, WIDE_BOX_KM) }

    private fun countriesInBox(lat: Double, lon: Double, halfKm: Double): List<String> {
        val x = lon * SCALE
        val y = lat * SCALE
        val halfY = halfKm / KM_PER_DEGREE * SCALE
        val halfX = halfY / max(cos(Math.toRadians(lat)), 0.01)
        val box = Box(x - halfX, y - halfY, x + halfX, y + halfY)

        val here = areas.filter { it.contains(x, y) }
        // 자료는 날짜 변경선에서 나뉘어 있다. 상자가 그 선을 넘으면 반대쪽도 본다.
        val boxes = buildList {
            add(box)
            if (box.x1 > HALF_TURN) add(Box(box.x0 - 2 * HALF_TURN, box.y0, box.x1 - 2 * HALF_TURN, box.y1))
            if (box.x0 < -HALF_TURN) add(Box(box.x0 + 2 * HALF_TURN, box.y0, box.x1 + 2 * HALF_TURN, box.y1))
        }
        val around = areas.filter { area -> boxes.any { area.borderCrosses(it) } }
        return (here + around).map { it.country }.distinct()
    }

    /** 짝수-홀수 규칙. 구멍도 고리로 들어 있어 따로 빼지 않아도 된다. */
    private fun Area.contains(x: Double, y: Double): Boolean {
        if (x < minX || x > maxX || y < minY || y > maxY) return false
        var inside = false
        for (ring in rings) ring.forEachEdge { ax, ay, bx, by ->
            if ((ay > y) != (by > y) && x < (bx - ax) * (y - ay) / (by - ay) + ax) inside = !inside
        }
        return inside
    }

    private fun Area.borderCrosses(box: Box): Boolean {
        if (box.x1 < minX || box.x0 > maxX || box.y1 < minY || box.y0 > maxY) return false
        for (ring in rings) ring.forEachEdge { ax, ay, bx, by ->
            if (edgeTouches(ax, ay, bx, by, box)) return true
        }
        return false
    }

    /** 선분이 상자에 닿는지 (Liang–Barsky) */
    private fun edgeTouches(ax: Double, ay: Double, bx: Double, by: Double, box: Box): Boolean {
        if (max(ax, bx) < box.x0 || min(ax, bx) > box.x1 || max(ay, by) < box.y0 || min(ay, by) > box.y1) return false
        var from = 0.0
        var to = 1.0
        fun clip(delta: Double, low: Double, high: Double): Boolean {
            if (delta == 0.0) return low <= 0.0 && high >= 0.0
            from = max(from, min(low / delta, high / delta))
            to = min(to, max(low / delta, high / delta))
            return from <= to
        }
        return clip(bx - ax, box.x0 - ax, box.x1 - ax) && clip(by - ay, box.y0 - ay, box.y1 - ay)
    }

    private inline fun IntArray.forEachEdge(action: (Double, Double, Double, Double) -> Unit) {
        var j = size - 2
        for (i in indices step 2) {
            action(this[j].toDouble(), this[j + 1].toDouble(), this[i].toDouble(), this[i + 1].toDouble())
            j = i
        }
    }

    companion object {
        /** 대략적인 위치의 오차(약 2km)에 국경 자료의 오차를 더해 넉넉히 잡은 값 */
        internal const val BOX_KM = 5.0
        internal const val WIDE_BOX_KM = 30.0

        private const val SCALE = 1e5
        private const val HALF_TURN = 180 * SCALE
        private const val KM_PER_DEGREE = 111.0

        /** 앱에 든 자료. 처음 쓸 때 한 번만 읽는다. */
        val bundled: CountryBorders by lazy {
            CountryBorders(checkNotNull(CountryBorders::class.java.getResourceAsStream(RESOURCE)) { RESOURCE })
        }

        private const val RESOURCE = "/com/devkorea1m/weatherwake/geo/borders.bin"

        private fun DataInputStream.varint(): Int {
            var value = 0
            var shift = 0
            while (true) {
                val b = readUnsignedByte()
                value = value or ((b and 0x7f) shl shift)
                if (b < 0x80) return value
                shift += 7
            }
        }

        private fun DataInputStream.zigzag(): Int = varint().let { (it ushr 1) xor -(it and 1) }

        private fun DataInputStream.code() = String(charArrayOf(readUnsignedByte().toChar(), readUnsignedByte().toChar()))

        private fun DataInputStream.ring(): IntArray {
            val ring = IntArray(varint() * 2)
            var x = 0
            var y = 0
            for (i in ring.indices step 2) {
                x += zigzag(); y += zigzag()
                ring[i] = x; ring[i + 1] = y
            }
            return ring
        }
    }
}
