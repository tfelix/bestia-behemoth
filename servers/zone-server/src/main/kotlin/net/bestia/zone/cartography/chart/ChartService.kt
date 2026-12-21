package net.bestia.zone.cartography.chart

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.protocol.OperationErrorProto.OpError
import net.bestia.worldgen.core.WorldWrap
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.account.persistence.findByIdOrThrow
import net.bestia.zone.cartography.CartographyConfig
import net.bestia.zone.cartography.coverage.Coverage
import net.bestia.zone.cartography.coverage.CoverageCodec
import net.bestia.zone.cartography.coverage.SurveyGrid
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.item.persistence.Item
import net.bestia.zone.item.persistence.ItemRepository
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.world.WorldService
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import net.bestia.zone.cartography.persistence.MapChart
import net.bestia.zone.cartography.persistence.MapChartRepository

/**
 * Everything that makes, joins and reads charts.
 *
 * Runs off the tick thread - every method here touches the database, so a caller on `zone-tick` has to reach it
 * through `AsyncJobExecutor` (see [net.bestia.zone.cartography.SurveyService], which is the one place that
 * does).
 *
 * ### Who may do what
 *
 * Surveying needs `CARTOGRAPHY`, and copying needs `COPY_CHART`, which comes with Cartography 2. Merging needs
 * nothing: anyone can buy two charts and join them, which is what makes charts worth trading. The skill checks
 * and the paper and ink are the caller's: the cast pays its reagents, and the web client pays them itself.
 *
 * ### A chart's ground never changes
 *
 * Every write here makes a new instance, a merge included, so the coverage of one instance is fixed once its row
 * exists. [HeldCharts] relies on that to cache charts by instance on the tick.
 *
 * ### No cache, deliberately
 *
 * [inventoryCoverage] reads rows every time it is asked, and the tile service will ask it often. The reason it
 * is not memoised here is that this class cannot see every event that would invalidate it: minting, merging and
 * copying all pass through here, but dropping a chart, looting one and eventually trading one do not. A cache
 * with three of its five invalidation points would serve a player ground they had sold. It belongs with the
 * tile service, which can watch inventory changes as a whole.
 *
 * What this class *can* see, it says: every write publishes a [ChartsChangedEvent], because the tile service's
 * own cache being stale here is not the ordinary cost of a cache. A tile of uncharted ground is a 404, and the
 * client remembers a 404 for as long as it holds the same charts - so a tile refused in the seconds after a
 * survey stays fog until the next one.
 */
@Service
class ChartService(
  private val worldService: WorldService,
  private val charts: MapChartRepository,
  private val inventoryService: InventoryService,
  private val itemRepository: ItemRepository,
  private val masterRepository: MasterRepository,
  private val events: ApplicationEventPublisher,
  private val cartographyConfig: CartographyConfig,
) {

  /**
   * Rebuilt per call rather than cached, so a regenerated world is never surveyed against the old lattice.
   * Two `ceil`s and an allocation; the alternative is a field that has to be invalidated on world load.
   */
  val grid: SurveyGrid get() = SurveyGrid(WorldWrap(worldService.config))

  /**
   * Turns a completed survey into a chart in the master's inventory. Takes no paper: the Cartography cast
   * already spent its paper and ink on the needle game, whether it was won or not.
   */
  @Transactional
  fun mint(masterId: Long, centreX: Double, centreY: Double, radiusMetres: Double): Result {
    val chartItem = itemRepository.findByIdentifier(CHART_IDENTIFIER)
    if (chartItem == null) {
      // items.yml is imported at boot, so this is a broken deployment rather than anything a player did.
      LOG.error { "items.yml is missing '$CHART_IDENTIFIER'; nobody can chart anything" }
      return Result.Refused(OpError.CHART_NOT_FOUND)
    }

    val coverage = Coverage(grid)
    coverage.fillDisc(centreX, centreY, radiusMetres)

    return Result.Ok(write(masterId, chartItem, coverage), chartItem, coverage.cellCount())
  }

  /**
   * Joins two held charts into a new one and destroys both. Consuming both is what keeps a merge from
   * duplicating a chart; making a new one is what keeps every instance's ground fixed.
   */
  @Transactional
  fun merge(masterId: Long, firstUniqueId: Long, secondUniqueId: Long): Result {
    if (firstUniqueId == secondUniqueId) return Result.Refused(OpError.CHART_MERGE_SAME)

    val grid = grid
    val first = heldChart(masterId, firstUniqueId) ?: return Result.Refused(OpError.CHART_NOT_FOUND)
    val second = heldChart(masterId, secondUniqueId) ?: return Result.Refused(OpError.CHART_NOT_FOUND)
    val union = readable(first, grid) ?: return Result.Refused(OpError.CHART_STALE_WORLD)
    union.orWith(readable(second, grid) ?: return Result.Refused(OpError.CHART_STALE_WORLD))
    val chartItem = first.itemInstance.item

    // Each row before its instance: the row references the instance.
    for (consumed in listOf(first, second)) {
      charts.delete(consumed)
      inventoryService.destroyInstance(masterId, consumed.itemInstance.id)
    }

    val mergedId = write(masterId, chartItem, union)
    LOG.debug { "Master $masterId merged charts $firstUniqueId and $secondUniqueId into $mergedId, ${union.cellCount()} cells" }
    return Result.Ok(mergedId, chartItem, union.cellCount())
  }

  /**
   * Duplicates a held chart, which is what lets one be sold without giving up the knowledge. The empty paper and
   * ink are the caller's to take.
   */
  @Transactional
  fun copy(masterId: Long, uniqueId: Long): Result {
    val source = heldChart(masterId, uniqueId) ?: return Result.Refused(OpError.CHART_NOT_FOUND)
    val coverage = readable(source, grid) ?: return Result.Refused(OpError.CHART_STALE_WORLD)

    val chartItem = source.itemInstance.item
    return Result.Ok(write(masterId, chartItem, coverage), chartItem, coverage.cellCount())
  }

  /**
   * The ground each chart in [masterId]'s bag covers, by instance id. A chart of a world that no longer exists is
   * listed as covering nothing, so a caller can tell it from one it has not asked about.
   */
  @Transactional(readOnly = true)
  fun heldCoverages(masterId: Long): Map<Long, Coverage> {
    val grid = grid
    val master = masterRepository.findByIdOrThrow(masterId)
    val held = master.container.slots.mapNotNull { it.itemInstance?.id }
    if (held.isEmpty()) return emptyMap()

    return charts.findAllByItemInstanceIdIn(held).associate { it.itemInstance.id to (readable(it, grid) ?: Coverage(grid)) }
  }


  /**
   * Everything a master can currently see: the union of the charts in their inventory.
   *
   * Charts written for another lattice or another world's shape are skipped rather than refused, because one
   * unreadable chart among five must not blank the map. They stay on the row, so a chart that becomes readable
   * again - it will not, but the data is not thrown away - is not lost.
   */
  @Transactional(readOnly = true)
  fun inventoryCoverage(masterId: Long): Coverage {
    val grid = grid
    val union = Coverage(grid)

    val master = masterRepository.findByIdOrThrow(masterId)
    val held = master.container.slots.mapNotNull { it.itemInstance?.id }
    if (held.isEmpty()) return union

    for (chart in charts.findAllByItemInstanceIdIn(held)) {
      union.orWith(readable(chart, grid) ?: continue)
    }

    return union
  }

  /**
   * The chart a master is given around [home], a voxel position: at creation, and again when a rebuilt world
   * wipes the charts they had (see [ChartCarryOver]).
   */
  @Transactional
  fun grantStarterChart(masterId: Long, home: Vec3L): Result {
    val voxelSize = worldService.config.voxelSize
    return grantStarterChart(masterId, home.x * voxelSize, home.y * voxelSize, cartographyConfig.starterChartRadiusMetres)
  }

  /** A starter chart of any size. Blank-free: there is nothing to consume at creation. */
  @Transactional
  fun grantStarterChart(masterId: Long, centreX: Double, centreY: Double, radiusMetres: Double): Result {
    val chartItem = itemRepository.findByIdentifier(CHART_IDENTIFIER)
      ?: return Result.Refused(OpError.CHART_NOT_FOUND)

    val coverage = Coverage(grid)
    coverage.fillDisc(centreX, centreY, radiusMetres)

    return Result.Ok(write(masterId, chartItem, coverage), chartItem, coverage.cellCount())
  }

  /** A chart of [coverage] for a GM, out of nothing: no survey and no blank. */
  @Transactional
  fun grantGmChart(masterId: Long, coverage: Coverage): Result {
    val chartItem = itemRepository.findByIdentifier(CHART_IDENTIFIER)
      ?: return Result.Refused(OpError.CHART_NOT_FOUND)

    return Result.Ok(write(masterId, chartItem, coverage), chartItem, coverage.cellCount())
  }

  /** Mints the instance, hangs a chart row off it, and answers the instance id. */
  private fun write(masterId: Long, chartItem: Item, coverage: Coverage): Long {
    val instance = inventoryService.mintInstanceForMaster(masterId, chartItem)
    charts.save(MapChart(instance, CoverageCodec.encode(coverage), worldService.record.shapeVersion))
    events.publishEvent(ChartsChangedEvent(this, masterId))

    return instance.id
  }

  private fun heldChart(masterId: Long, uniqueId: Long): MapChart? {
    val instance = inventoryService.heldInstance(masterId, uniqueId) ?: return null
    return charts.findByItemInstanceId(instance.id)
  }

  /** The chart's coverage, or null when it describes a world or a lattice that no longer applies. */
  private fun readable(chart: MapChart, grid: SurveyGrid): Coverage? {
    if (chart.worldShapeVersion != worldService.record.shapeVersion) {
      LOG.debug { "Chart ${chart.id} was surveyed in shape ${chart.worldShapeVersion}, discarding it" }
      return null
    }
    if (!CoverageCodec.isReadableBy(chart.coverage, grid)) {
      LOG.debug { "Chart ${chart.id} was written for another survey lattice, discarding it" }
      return null
    }

    return CoverageCodec.decode(chart.coverage, grid)
  }

  /** What happened, in terms the caller can either report to a client or act on. */
  sealed interface Result {

    /**
     * @property uniqueId the chart instance the player now holds
     * @property item its template, which is what the live inventory mirror needs to list it
     * @property cells how much ground it covers, for logging and for the client's own display
     */
    data class Ok(
      val uniqueId: Long,
      val item: Item,
      val cells: Long,
    ) : Result

    data class Refused(val error: OpError) : Result
  }

  companion object {

    /** `items.yml` identifiers. Charting is the only thing that reads them, so they live here. */
    const val CHART_IDENTIFIER = "chart"
    const val BLANK_IDENTIFIER = "chart_blank"

    private val LOG = KotlinLogging.logger { }
  }
}
