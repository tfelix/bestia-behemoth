package net.bestia.zone.item.mining.deposit

import net.bestia.worldgen.resource.DepositChannels
import net.bestia.worldgen.resource.GradeMix
import net.bestia.worldgen.resource.OreBody
import net.bestia.worldgen.resource.ResourceType
import net.bestia.worldgen.vector.FeatureKind
import net.bestia.worldgen.vector.PointMarker
import net.bestia.worldgen.voxel.OreBlocks
import net.bestia.zone.world.WorldRecreatedEvent
import net.bestia.zone.world.WorldService
import org.springframework.context.event.EventListener
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component
import kotlin.math.floor

/**
 * Every generated orebody whose blocks are ore and nothing else, so it can be counted out.
 *
 * Marble, clay and obsidian are left out: their block is ordinary rock as well, so a count would take in the
 * hillside around them. Those deposits never run out.
 */
@Component
class OreDeposits(
  private val worldService: WorldService,
) {

  private class Index(val byId: Map<Long, OreDeposit>, val byCell: Map<Long, List<OreDeposit>>)

  @Volatile
  private var cached: Index? = null

  fun byId(id: Long): OreDeposit? {
    return index().byId[id]
  }

  /** The body under the column at [east], [north] (metres), or null. Unique: bodies are kilometres apart. */
  fun depositAt(east: Double, north: Double): OreDeposit? {
    return index().byCell[cellOf(east, north)]?.firstOrNull { it.covers(east, north) }
  }

  /** Bodies whose centre lies within [range] metres of [east], [north]. */
  fun within(east: Double, north: Double, range: Double): List<OreDeposit> {
    return index().byId.values.filter { it.distanceTo(east, north) <= range }
  }

  private fun index(): Index {
    return cached ?: synchronized(this) {
      cached ?: build().also { cached = it }
    }
  }

  private fun build(): Index {
    val generated = worldService.generated
    val meanYieldKg = GradeMix().meanYieldKg
    val deposits = generated.world.features.all()
      .asSequence()
      .filterIsInstance<PointMarker>()
      .filter { it.kind == FeatureKind.ORE_DEPOSIT }
      .mapNotNull { marker ->
        val type = ResourceType.entries.getOrNull(marker.attribute(DepositChannels.TYPE).toInt())
          ?: return@mapNotNull null
        val yields = generated.materializer.yieldOf(marker)
        if (OreBlocks.blocksFor(yields) == null) return@mapNotNull null

        OreDeposit(
          id = marker.id.value,
          x = marker.position.x,
          y = marker.position.y,
          radius = marker.attribute(DepositChannels.RADIUS),
          depth = marker.attribute(DepositChannels.DEPTH),
          type = type,
          yields = yields,
          expectedVoxels = OreBody.voxelsInTons(marker.attribute(DepositChannels.TONS), meanYieldKg),
        )
      }
      .toList()

    // A body sits in every cell its disc touches, so one cell lookup answers for any column.
    val byCell = HashMap<Long, MutableList<OreDeposit>>()
    for (deposit in deposits) {
      val minX = floor((deposit.x - deposit.radius) / CELL_METRES).toLong()
      val maxX = floor((deposit.x + deposit.radius) / CELL_METRES).toLong()
      val minY = floor((deposit.y - deposit.radius) / CELL_METRES).toLong()
      val maxY = floor((deposit.y + deposit.radius) / CELL_METRES).toLong()
      for (cx in minX..maxX) {
        for (cy in minY..maxY) {
          byCell.getOrPut(key(cx, cy)) { ArrayList() } += deposit
        }
      }
    }

    return Index(deposits.associateBy { it.id }, byCell)
  }

  @EventListener
  @Order(WorldRecreatedEvent.ListenerOrder.ORE_DEPOSITS)
  fun handleWorldRecreated(event: WorldRecreatedEvent) {
    cached = null
  }

  private companion object {
    /** Wider than the widest body, so a disc touches at most four cells. */
    const val CELL_METRES = 512.0

    fun cellOf(east: Double, north: Double): Long {
      return key(floor(east / CELL_METRES).toLong(), floor(north / CELL_METRES).toLong())
    }

    fun key(cx: Long, cy: Long): Long {
      return (cx shl 32) or (cy and 0xFFFFFFFFL)
    }
  }
}
