package net.bestia.zone.faction.deed

import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.world.WorldService
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration

/** Covenant weeks count in real days from the birth of the world, starting at 0. */
@Component
class CovenantWeeks(
  private val worldService: WorldService,
  private val config: FactionConfig,
  private val clock: Clock = Clock.systemUTC(),
) {

  fun current(): Int {
    val age = Duration.between(worldService.record.createdAt, clock.instant())
    return (age.toDays() / config.covenantWeekDays).toInt()
  }
}
