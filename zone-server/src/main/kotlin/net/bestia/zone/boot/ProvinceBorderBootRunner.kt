package net.bestia.zone.boot

import net.bestia.bus.contract.MapMarker
import net.bestia.bus.contract.MapMarkerStyle
import net.bestia.bus.contract.MapShape
import net.bestia.zone.cartography.marker.MapMarkers
import net.bestia.zone.cartography.marker.ProvinceOutlines
import net.bestia.zone.place.ecs.PlaceRegionService
import net.bestia.zone.place.ecs.ProvinceService
import net.bestia.zone.world.WorldService
import org.springframework.boot.CommandLineRunner
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component
import kotlin.math.ceil

/**
 * Puts the province borders on the map once per boot; they never move while the world stands. Traced on the place
 * region grid, then smoothed, so a border reads as a line and not as the grid's staircase.
 */
@Component
@Order(114)
class ProvinceBorderBootRunner(
  private val provinces: ProvinceService,
  private val regions: PlaceRegionService,
  private val worldService: WorldService,
  private val markers: MapMarkers,
) : CommandLineRunner {

  override fun run(vararg args: String?) {
    val cell = regions.regions.cellSize
    val widthCells = ceil(worldService.config.widthMetres / cell).toInt()
    val heightCells = ceil(worldService.config.heightMetres / cell).toInt()
    val outlines = ProvinceOutlines.trace(widthCells, heightCells, cell) { x, y ->
      provinces.provinceAt((x + 0.5) * cell, (y + 0.5) * cell)?.index ?: -1
    }

    val borders = outlines.flatMap { (index, rings) ->
      rings.mapIndexed { ring, points ->
        val outline = MapShape.Polygon(points).simplified(cell * STAIRCASE_SMOOTHING)
        MapMarker("$LAYER:$index-$ring", MapMarkerStyle.PROVINCE, outline, provinces.provinces.provinces[index].name, fogged = true)
      }
    }
    markers.replaceLayer(LAYER, borders)
  }

  private companion object {
    const val LAYER = "province"

    /** Cuts each step of the grid's staircase into one slanted line, but keeps a real bend of a cell or more. */
    const val STAIRCASE_SMOOTHING = 0.75
  }
}
