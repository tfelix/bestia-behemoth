package net.bestia.zone.cartography.chart

import com.github.benmanes.caffeine.cache.Cache
import com.github.benmanes.caffeine.cache.Caffeine
import net.bestia.worldgen.core.WorldWrap
import net.bestia.worldgen.vector.Aabb
import net.bestia.zone.cartography.coverage.AreaCoverage
import net.bestia.zone.cartography.coverage.Coverage
import net.bestia.zone.cartography.coverage.SurveyGrid
import net.bestia.zone.place.ecs.PlaceRegionService
import net.bestia.zone.world.WorldService
import org.springframework.stereotype.Service
import java.util.UUID
import kotlin.math.sqrt

/**
 * The named regions a master has charted some of, for lettering across the map.
 *
 * Everything about a region is measured on the charted cells alone. The region's own centre or size would tell a
 * player where the ground beyond their chart lies.
 */
@Service
class ChartedRegionService(
  private val worldService: WorldService,
  private val charted: ChartedGround,
  private val places: PlaceRegionService,
) {

  /** [x] and [y] are a charted spot deep inside the region, [spanMetres] the side of a square of the charted area. */
  data class ChartedRegion(
    val id: Int,
    val name: String,
    val x: Double,
    val y: Double,
    val isWater: Boolean,
    val spanMetres: Double,
  )

  class ChartedRegions(val etag: String, val regions: List<ChartedRegion>)

  /** By what is charted, so masters with the same charts share an entry and a new chart needs no eviction. */
  private val byCoverage: Cache<AreaCoverage, ChartedRegions> = Caffeine.newBuilder().maximumSize(MAX_COVERAGES).build()

  fun regions(masterId: Long): ChartedRegions {
    val coverage = charted.of(masterId)
    val config = worldService.config
    val wholeWorld = Aabb(0.0, 0.0, config.widthMetres, config.heightMetres)

    return byCoverage.get(coverage.coverageOf(wholeWorld)) {
      val regions = regionsIn(coverage)
      // Of the answer itself: a build that names regions differently changes no version an ETag could carry.
      ChartedRegions("\"r-${UUID.nameUUIDFromBytes(regions.toString().toByteArray())}\"", regions)
    }
  }

  private fun regionsIn(coverage: Coverage): List<ChartedRegion> {
    val partition = places.regions
    val squares = ChartedSquares(coverage, WorldWrap(worldService.config), partition.cellSize)

    return squares.all
      .groupBy { partition.indexAt(it.middle.x, it.middle.y) }
      .toSortedMap()
      .map { (index, part) ->
        val region = partition.regions[index]
        val spot = squares.innermostSpot(part)
        val spanMetres = sqrt(part.sumOf { it.cells }.toDouble()) * SurveyGrid.CELL_METRES

        ChartedRegion(index, region.name, spot.x, spot.y, region.isWater, spanMetres)
      }
  }

  private companion object {
    const val MAX_COVERAGES = 200L
  }
}
