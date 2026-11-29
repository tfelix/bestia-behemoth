package net.bestia.zone.weather

import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.world.stream.ChunkCoords
import net.bestia.zone.world.stream.ChunkService
import org.springframework.stereotype.Service

/** The world's answer to [StormSky]. */
@Service
class WeatherStormSky(
  private val weather: WeatherService,
  private val chunkService: ChunkService,
) : StormSky {

  override fun isStormAt(at: Vec3L): Boolean {
    if (!chunkService.isReady) return false
    val elevation = ChunkCoords.elevationOf(chunkService.config, at.z)

    return weather.at(at.x, at.y, elevation).state.kind in StormSky.STORMS
  }
}
