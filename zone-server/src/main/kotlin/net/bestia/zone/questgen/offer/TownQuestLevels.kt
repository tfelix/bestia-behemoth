package net.bestia.zone.questgen.offer

import net.bestia.zone.questgen.QuestgenConfig
import net.bestia.zone.spawn.ecs.ambient.AmbientSiteResolver
import net.bestia.zone.world.settlement.SettlementSiteIndex
import net.bestia.zone.world.settlement.StartTownMarkets
import org.springframework.stereotype.Component
import kotlin.math.min

/**
 * How hard a quest a town may offer: a little harder than the wild country around it. So a beginner who asks
 * around in a start town is not sent to the end of the world. Off the tick.
 */
@Component
class TownQuestLevels(
  private val sites: SettlementSiteIndex,
  private val danger: AmbientSiteResolver,
  private val startTowns: StartTownMarkets,
  private val config: QuestgenConfig,
) {

  fun hardestFor(town: Int): Int {
    val centre = sites.siteOf(town)?.centre
    val aroundTown = centre?.let { danger.levelsAt(it.x, it.y).last } ?: 0
    val hardest = aroundTown + config.levelBand

    return if (startTowns.isStartTown(town)) min(hardest, config.startTownMaxLevel) else hardest
  }
}
