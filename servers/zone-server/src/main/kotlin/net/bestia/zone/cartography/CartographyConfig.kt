package net.bestia.zone.cartography

import net.bestia.zone.cartography.tile.MapWorldKey
import org.springframework.boot.context.properties.ConfigurationProperties

/**
 * Tuning for surveying and for the charts it produces.
 *
 * Only the numbers that are genuinely balance knobs live here. The survey *cell* deliberately does not - see
 * [net.bestia.zone.cartography.coverage.SurveyGrid.CELL_METRES], which is positional in every stored chart and
 * cannot be changed without reinterpreting them.
 *
 * @property starterChartRadiusMetres radius of the chart a new master is created holding. Charts are the only
 *   source of map knowledge, so without this a fresh master's map and minimap are blank - see
 *   `MasterFactory`. Deliberately generous: a chart of a village and its fields reads as a broken map at the
 *   zoom the overlay opens at, and a new player has no way to tell the two apart. Five kilometres, a rank-5
 *   survey's worth, is enough ground to orient by and to set out from, and costs the surveying skill nothing it can sell -
 *   what `CARTOGRAPHY` is for is charting somewhere *else*.
 * @property cacheDir root of the on-disk tile cache. One directory per [MapWorldKey] beneath it, so deleting the
 *   lot costs render time and nothing else - tiles are a pure function of the world and the styles.
 * @property levels the zoom levels the map serves, as [net.bestia.zone.cartography.tile.TileId] levels: 0 is one
 *   metre per pixel, and each level up doubles that. Empty serves every level the world has.
 * @property prerender whether the zone renders every tile of every served level in the background after boot.
 *   Without it a tile is rendered when it is first asked for.
 * @property prerenderThreads how many threads that takes. Each holds its own rasters, so memory is the limit.
 * @property renderThreads how many threads at most draw the tiles players ask for. They take cores and heap from the
 *   running world, so never more than half the cores are used, whatever this says.
 */
@ConfigurationProperties("cartography")
data class CartographyConfig(
  val starterChartRadiusMetres: Double,
  val cacheDir: String,
  val levels: List<Int> = emptyList(),
  val prerender: Boolean = false,
  val prerenderThreads: Int = 1,
  val renderThreads: Int = 2,
) {

  init {
    require(prerenderThreads >= 1) { "cartography.prerender-threads must be at least 1, was $prerenderThreads" }
    require(renderThreads >= 1) { "cartography.render-threads must be at least 1, was $renderThreads" }
  }
}
