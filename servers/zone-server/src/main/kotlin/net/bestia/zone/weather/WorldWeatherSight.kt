package net.bestia.zone.weather

import net.bestia.worldgen.climate.WeatherState
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.structure.Roofs
import net.bestia.zone.world.stream.ChunkCoords
import net.bestia.zone.world.stream.ChunkService
import net.bestia.zone.world.time.BestiaClock
import org.springframework.stereotype.Service
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.floor

/**
 * The world's answer to [WeatherSight].
 *
 * Every agent asks twice a second, so the weather is read once per region, height band and Bestia hour, at the
 * region's centre. A roof keeps the weather off, and a species sees as far as ever in a weather it likes.
 */
@Service
class WorldWeatherSight(
  private val weather: WeatherService,
  private val chunkService: ChunkService,
  private val clock: BestiaClock,
  private val roofs: Roofs? = null,
  private val speciesTaste: SpeciesWeatherTaste? = null,
) : WeatherSight {

  private data class BandKey(val regionId: Int, val band: Long)

  private val states = ConcurrentHashMap<BandKey, WeatherState>()

  @Volatile
  private var cachedHour = Long.MIN_VALUE

  override fun sightShareAt(at: Vec3L, speciesId: Long?): Double {
    if (!chunkService.isReady) return FULL_SIGHT

    val state = stateAt(at)
    val share = WeatherVisibility.sightShareOf(state)
    if (share >= FULL_SIGHT) return FULL_SIGHT
    if (speciesId != null && speciesTaste?.weatherTasteOf(speciesId)?.likes?.contains(state.kind) == true) {
      return FULL_SIGHT
    }
    if (!state.kind.ignoresShelter && roofs?.isRoofedAt(at) == true) return FULL_SIGHT

    return share
  }

  private fun stateAt(at: Vec3L): WeatherState {
    val hour = Math.floorDiv(clock.now().absoluteSecond, BESTIA_SECONDS_PER_HOUR)
    if (hour != cachedHour) {
      states.clear()
      cachedHour = hour
    }

    val elevation = ChunkCoords.elevationOf(chunkService.config, at.z)
    val key = BandKey(weather.regionOf(at.x, at.y), floor(elevation / BAND_METRES).toLong())

    return states.computeIfAbsent(key) {
      val (centreX, centreY) = weather.regionCentreVoxel(key.regionId)
      weather.at(centreX, centreY, (key.band + 0.5) * BAND_METRES).state
    }
  }

  private companion object {
    const val FULL_SIGHT = 1.0
    const val BESTIA_SECONDS_PER_HOUR = 3_600L

    /** Snow or rain is decided by the temperature, which falls with height: a mountain top may stand in a blizzard. */
    const val BAND_METRES = 100.0
  }
}
