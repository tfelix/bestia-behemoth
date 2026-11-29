package net.bestia.zone.faction.covenant

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.config.BootCompletion
import net.bestia.zone.faction.deed.CovenantWeeks
import net.bestia.zone.faction.persistence.CovenantWeekRepository
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/** Scores every Covenant week once it is over, oldest first, also the weeks the server slept through. */
@Component
class CovenantJob(
  private val weeks: CovenantWeeks,
  private val records: CovenantWeekRepository,
  private val scoring: CovenantScoring,
  private val standing: CovenantStanding,
  private val boot: BootCompletion,
) {

  @Scheduled(fixedDelay = RUN_EVERY_MS, initialDelay = FIRST_RUN_MS)
  fun run() {
    if (boot.isComplete) {
      scoreDue()
    }
  }

  @Synchronized
  fun scoreDue() {
    val current = weeks.current()
    var next = (records.findTopByOrderByWeekDesc()?.week ?: -1) + 1
    while (next < current) {
      scoring.score(next)
      LOG.info { "Covenant week $next scored" }
      next++
    }
    standing.refresh(current)
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
    const val RUN_EVERY_MS = 60_000L
    const val FIRST_RUN_MS = 5_000L
  }
}
