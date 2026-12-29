package com.devkorea1m.weatherwake

import com.devkorea1m.weatherwake.geo.CountryBorders
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 직접 고르는 도시 목록이 모두 제 나라로 잡히는지. 목록은 화면 코드 안에 있어 소스에서 읽는다. */
class CityPresetsTest {

    private val byCountry: Map<String, List<Triple<String, Double, Double>>> by lazy {
        val source = File("src/main/java/com/devkorea1m/weatherwake/LocationSettingActivity.kt").readText()
        val codes = mapOf("korea" to "KR", "us" to "US", "gb" to "GB", "au" to "AU")
        val city = Regex("""LatLon\((-?[\d.]+), (-?[\d.]+), "([^"]+)"\)""")
        source.split(Regex("""private val (?=\w+Presets)""")).drop(1).associate { block ->
            codes.getValue(block.substringBefore("Presets")) to city.findAll(block)
                .map { Triple(it.groupValues[3], it.groupValues[1].toDouble(), it.groupValues[2].toDouble()) }.toList()
        }
    }

    @Test fun `목록을 빠짐없이 읽었다`() {
        assertEquals(setOf("KR", "US", "GB", "AU"), byCountry.keys)
        assertEquals(394, byCountry.values.sumOf { it.size })
    }

    @Test fun `모든 도시가 제 나라로 잡힌다`() {
        val wrong = byCountry.flatMap { (country, cities) ->
            cities.mapNotNull { (name, lat, lon) ->
                val near = CountryBorders.bundled.countriesNear(lat, lon)
                "$name $near".takeIf { near.firstOrNull() != country }
            }
        }
        assertTrue("$wrong", wrong.isEmpty())
    }
}
