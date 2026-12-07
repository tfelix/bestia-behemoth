package net.bestia.zone.weather

import net.bestia.worldgen.climate.WeatherKind
import net.bestia.worldgen.climate.WeatherState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import kotlin.test.assertTrue

class WeatherVisibilityTest {

  @Test
  fun `a clear or cloudy sky leaves full sight`() {
    assertEquals(1.0, WeatherVisibility.sightShareOf(state(WeatherKind.CLEAR, 0.0)), DELTA)
    assertEquals(1.0, WeatherVisibility.sightShareOf(state(WeatherKind.CLOUDY, 1.0)), DELTA)
  }

  @Test
  fun `thicker fog takes more sight, down to the floor`() {
    val light = WeatherVisibility.sightShareOf(state(WeatherKind.FOG, 0.0))
    val thick = WeatherVisibility.sightShareOf(state(WeatherKind.FOG, 1.0))

    assertEquals(0.35 + 0.65 * 0.45, light, DELTA)
    assertEquals(0.35 + 0.65 * 0.07, thick, DELTA)
  }

  @Test
  fun `an eight metre mob sees three metres in a full whiteout and seven in light rain`() {
    val sight = 8.0

    assertEquals(3, Math.round(sight * WeatherVisibility.sightShareOf(state(WeatherKind.BLIZZARD, 1.0))).toInt())
    assertEquals(7, Math.round(sight * WeatherVisibility.sightShareOf(state(WeatherKind.RAIN, 0.0))).toInt())
  }

  @Test
  fun `no weather takes sight below the floor`() {
    for (kind in WeatherKind.entries) {
      for (intensity in listOf(0.0, 0.5, 1.0, 2.0)) {
        assertTrue(WeatherVisibility.sightShareOf(state(kind, intensity)) >= WeatherVisibility.SIGHT_FLOOR, "$kind $intensity")
      }
    }
  }

  private fun state(kind: WeatherKind, intensity: Double): WeatherState {
    return WeatherState(kind, intensity = intensity, cloudCover = 0.5, windSpeed = 0.0, windDirection = 0.0)
  }

  private companion object {
    const val DELTA = 1e-9
  }
}
