package net.bestia.zone.pantheon

import net.bestia.worldgen.civ.BuildingFunction
import net.bestia.worldgen.civ.SettlementTier
import net.bestia.worldgen.vector.Vec2d
import net.bestia.zone.world.WorldRecreatedEvent
import net.bestia.zone.world.settlement.SettlementSiteIndex
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component
import kotlin.math.hypot

/**
 * The standing towns with a temple and a god. A hamlet may have no temple, and a temple whose god the history
 * forgot serves nobody. Worked out once per world, as towns do not move.
 */
@Component
class TempleTowns(
  private val sites: SettlementSiteIndex,
  private val patrons: TownPatrons,
) {

  @Volatile
  private var cached: Map<Int, Vec2d>? = null

  /** Each temple town's centre, in metres. */
  val centres: Map<Int, Vec2d>
    get() = cached ?: synchronized(this) { cached ?: find().also { cached = it } }

  val all: Set<Int>
    get() = centres.keys

  /** The [count] temple towns nearest [town], nearest first. */
  fun neighboursOf(town: Int, count: Int): List<Int> {
    val at = centres[town] ?: return emptyList()

    return centres.filterKeys { it != town }.entries
      .sortedBy { (_, centre) -> hypot(centre.x - at.x, centre.y - at.y) }
      .take(count)
      .map { it.key }
  }

  @EventListener
  fun handleWorldRecreated(event: WorldRecreatedEvent) {
    cached = null
  }

  private fun find(): Map<Int, Vec2d> {
    return sites.sitesOf(SettlementTier.entries.toSet())
      .filter { it.buildingsOf(BuildingFunction.TEMPLE).isNotEmpty() && patrons.of(it.index) != null }
      .associate { it.index to it.centre }
  }
}
