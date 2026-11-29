package net.bestia.zone.faction.deed

import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.world.WorldService
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration

/** Covenant weeks count in real days from the birth of the world, starting at 0. A GM can move them on. */
@Component
class CovenantWeeks(
  private val worldService: WorldService,
  private val config: FactionConfig,
  private val clock: Clock = Clock.systemUTC(),
) {

  /** Weeks a GM ended early. Only in memory: a restart goes back to the real week. */
  @Volatile
  private var endedEarly = 0

  fun current(): Int {
    val age = Duration.between(worldService.record.createdAt, clock.instant())
    return (age.toDays() / config.covenantWeekDays).toInt() + endedEarly
  }

  fun endEarly() {
    endedEarly++
  }
}
