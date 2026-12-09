package net.bestia.zone.faction.covenant

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.config.BootCompletion
import net.bestia.zone.cluster.JobLeases
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.faction.deed.CovenantWeeks
import net.bestia.zone.faction.deed.DeedTallies
import net.bestia.zone.faction.deed.FactionDeed
import net.bestia.zone.faction.persistence.CovenantWeekRepository
import net.bestia.zone.faction.temple.Temple
import net.bestia.zone.faction.temple.TempleRegistry
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/**
 * Scores every Covenant week once it is over, oldest first, also the weeks the server slept through. Before a week is
 * scored, every standing temple counts for it as a deed of its Order.
 */
@Component
class CovenantJob(
  private val weeks: CovenantWeeks,
  private val records: CovenantWeekRepository,
  private val scoring: CovenantScoring,
  private val standing: CovenantStanding,
  private val boot: BootCompletion,
  private val temples: TempleRegistry,
  private val tallies: DeedTallies,
  private val world: WorldView,
  private val config: FactionConfig,
  private val leases: JobLeases = JobLeases.ALL_HELD,
) {

  @Scheduled(fixedDelay = RUN_EVERY_MS, initialDelay = FIRST_RUN_MS)
  fun run() {
    if (!boot.isComplete) return

    // A week is scored once. Every node reads the result, as each keeps the standing in its own memory.
    if (leases.holds(JobLeases.DUE_DATES)) scoreDue() else standing.refresh(weeks.current())
  }

  @Synchronized
  fun scoreDue() {
    val current = weeks.current()
    var next = (records.findTopByOrderByWeekDesc()?.week ?: -1) + 1
    val standingTemples = world.read { temples.all().filter { it.standing } }
    while (next < current) {
      creditStanding(standingTemples, next)
      scoring.score(next)
      LOG.info { "Covenant week $next scored" }
      next++
    }
    standing.refresh(current)
  }

  /** A citadel counts on its own, and doubles the weekly deeds of its Order's temples (factions.md#the-citadel). */
  private fun creditStanding(standingTemples: List<Temple>, week: Int) {
    val citadels = standingTemples.filter { it.citadel }.map { it.faction }.toSet()
    for (temple in standingTemples) {
      val deed = if (temple.citadel) FactionDeed.CITADEL_STANDING else FactionDeed.TEMPLE_STANDING
      val factor = if (!temple.citadel && temple.faction in citadels) CITADEL_FACTOR else 1
      tallies.add(deed, temple.faction, temple.provinceIndex, week, config.deeds.pointsFor(deed) * factor)
    }
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
    const val CITADEL_FACTOR = 2
    const val RUN_EVERY_MS = 60_000L
    const val FIRST_RUN_MS = 5_000L
  }
}
