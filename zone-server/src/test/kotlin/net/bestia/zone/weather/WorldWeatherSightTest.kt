package net.bestia.zone.weather

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.worldgen.climate.Temperature
import net.bestia.worldgen.climate.WeatherKind
import net.bestia.worldgen.climate.WeatherState
import net.bestia.worldgen.core.WorldConfig
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.world.stream.ChunkService
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.world.time.BestiaDateTime
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class WorldWeatherSightTest {

  private var nowHour = 1_000L
  private var kind = WeatherKind.FOG

  private val clock = mockk<BestiaClock> {
    every { now() } answers { dateTime(nowHour * SECONDS_PER_HOUR) }
  }

  private val weather = mockk<WeatherService> {
    every { regionOf(any(), any()) } returns REGION
    every { regionCentreVoxel(REGION) } returns (0L to 0L)
    every { at(any(), any(), any()) } answers {
      val state = WeatherState(kind, intensity = 1.0, cloudCover = 1.0, windSpeed = 0.0, windDirection = 0.0)
      WeatherAt(REGION, state, Temperature(5.0))
    }
  }

  private val chunks = mockk<ChunkService> {
    every { isReady } returns true
    every { config } returns WorldConfig(seed = 1L)
  }

  private val roofedSpot = Vec3L(9, 9, 0)
  private val thickFog = WeatherVisibility.sightShareOf(
    WeatherState(WeatherKind.FOG, intensity = 1.0, cloudCover = 1.0, windSpeed = 0.0, windDirection = 0.0)
  )

  private val sight = WorldWeatherSight(
    weather,
    chunks,
    clock,
    roofs = { at -> at == roofedSpot },
    speciesTaste = { speciesId -> if (speciesId == WISP) WeatherTaste(likes = setOf(WeatherKind.FOG)) else null },
  )

  @Test
  fun `fog in the open shrinks sight`() {
    assertEquals(thickFog, sight.sightShareAt(Vec3L(1, 1, 0), speciesId = WOLF), DELTA)
  }

  @Test
  fun `a species that likes the weather keeps its sight`() {
    assertEquals(1.0, sight.sightShareAt(Vec3L(1, 1, 0), speciesId = WISP), DELTA)
  }

  @Test
  fun `under a roof the fog does not reach, a mana storm does`() {
    assertEquals(1.0, sight.sightShareAt(roofedSpot, speciesId = null), DELTA)

    kind = WeatherKind.MANA_STORM
    nowHour += 1

    assertEquals(0.35 + 0.65 * 0.55, sight.sightShareAt(roofedSpot, speciesId = null), DELTA)
  }

  @Test
  fun `the weather is read once per region, height band and hour`() {
    sight.sightShareAt(Vec3L(1, 1, 0), speciesId = null)
    sight.sightShareAt(Vec3L(500, 700, 0), speciesId = WOLF)
    nowHour += 1
    sight.sightShareAt(Vec3L(1, 1, 0), speciesId = null)

    verify(exactly = 2) { weather.at(any(), any(), any()) }
  }

  @Test
  fun `before the world is loaded every creature sees fully`() {
    every { chunks.isReady } returns false

    assertEquals(1.0, sight.sightShareAt(Vec3L(1, 1, 0), speciesId = WOLF), DELTA)
  }

  private fun dateTime(second: Long): BestiaDateTime {
    return mockk { every { absoluteSecond } returns second }
  }

  private companion object {
    const val REGION = 3
    const val SECONDS_PER_HOUR = 3_600L
    const val WOLF = 1L
    const val WISP = 2L
    const val DELTA = 1e-9
  }
}
