package net.bestia.zone.faction.covenant

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.worldgen.core.Faction
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.doomsday.WorldEndedEvent
import net.bestia.zone.doomsday.persistence.WorldLegacyRepository
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.faction.persistence.CovenantWeekRepository
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.persistence.WorldRepository
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component

/**
 * Pays the Orders at the world's end and names the winner. The world and its legacy remember both, in the world end's
 * own transaction, before the restart reads them.
 */
@Component
class CovenantWorldEnd(
  private val records: CovenantWeekRepository,
  private val masters: MasterRepository,
  private val legacies: WorldLegacyRepository,
  private val worlds: WorldRepository,
  private val worldService: WorldService,
  config: FactionConfig,
) {

  private val finale = CovenantFinale(config.covenant)

  @EventListener
  fun onWorldEnded(event: WorldEndedEvent) {
    // The world must end whatever goes wrong here: a lost tally is a smaller harm than a world that never ends.
    runCatching { pay(event) }.onFailure { LOG.error(it) { "The Covenant could not pay the Orders at the world's end" } }
  }

  private fun pay(event: WorldEndedEvent) {
    val world = worldService.record
    val members = Faction.entries.associateWith { masters.countByFaction(it) }
    val outcome = finale.of(records.findAll(), event.legacy.tPercent, members, world.seed)

    val legacy = event.legacy
    outcome.totals.forEach { (faction, points) -> legacy.setAdvantage(faction, points) }
    legacy.winningFaction = outcome.winner
    legacies.save(legacy)
    world.winningFaction = outcome.winner
    worlds.save(world)
    LOG.warn { "The world was won by ${outcome.winner}: ${outcome.totals}, tallies ${outcome.tallies}" }
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
