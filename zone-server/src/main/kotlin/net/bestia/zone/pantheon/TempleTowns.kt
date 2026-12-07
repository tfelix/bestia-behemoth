package net.bestia.zone.pantheon

import net.bestia.worldgen.civ.BuildingFunction
import net.bestia.worldgen.civ.SettlementTier
import net.bestia.zone.world.WorldRecreatedEvent
import net.bestia.zone.world.settlement.SettlementSiteIndex
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component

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
  private var cached: Set<Int>? = null

  val all: Set<Int>
    get() = cached ?: synchronized(this) { cached ?: find().also { cached = it } }

  @EventListener
  fun handleWorldRecreated(event: WorldRecreatedEvent) {
    cached = null
  }

  private fun find(): Set<Int> {
    return sites.sitesOf(SettlementTier.entries.toSet())
      .filter { it.buildingsOf(BuildingFunction.TEMPLE).isNotEmpty() && patrons.of(it.index) != null }
      .map { it.index }
      .toSet()
  }
}
