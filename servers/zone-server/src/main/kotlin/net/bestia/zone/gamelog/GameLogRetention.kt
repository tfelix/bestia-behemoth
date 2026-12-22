package net.bestia.zone.gamelog

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.cluster.JobLeases
import net.bestia.zone.config.GameLogConfig
import net.bestia.zone.gamelog.persistence.GameLogDays
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneOffset

/** Keeps the log to [GameLogConfig.retentionDays]. The tallies and highlights of the worlds stay. */
@Component
class GameLogRetention(
  private val config: GameLogConfig,
  private val days: GameLogDays,
  private val leases: JobLeases,
  private val clock: Clock = Clock.systemUTC(),
) {

  @Scheduled(fixedDelay = EVERY_MS, initialDelay = FIRST_AFTER_MS)
  fun run() {
    if (!leases.holds(JobLeases.HOUSEKEEPING)) {
      return
    }
    val today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC)
    days.prepareUntil(today.plusDays(DAYS_AHEAD), today)
    val dropped = days.dropBefore(today.minusDays(config.retentionDays.toLong()))
    if (dropped > 0) {
      LOG.info { "Dropped $dropped day(s) of the game log older than ${config.retentionDays} days" }
    }
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }

    const val EVERY_MS = 3_600_000L
    const val FIRST_AFTER_MS = 30_000L
    const val DAYS_AHEAD = 3L
  }
}
