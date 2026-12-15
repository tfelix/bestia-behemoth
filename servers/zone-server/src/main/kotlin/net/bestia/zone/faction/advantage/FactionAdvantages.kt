package net.bestia.zone.faction.advantage

import net.bestia.worldgen.core.Faction
import net.bestia.zone.config.BootCompletion
import net.bestia.zone.doomsday.persistence.WorldLegacyRepository
import net.bestia.zone.world.WorldRecreatedEvent
import net.bestia.zone.world.WorldService
import org.springframework.context.event.EventListener
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/** The Advantage Points each Order brought from the world before this one. Held in memory for the tick. */
@Component
class FactionAdvantages(
  private val legacies: WorldLegacyRepository,
  private val worldService: WorldService,
  private val boot: BootCompletion,
) {

  @Volatile
  private var points: Map<Faction, Int> = emptyMap()

  fun pointsOf(faction: Faction): Int {
    return points[faction] ?: 0
  }

  /** Once a minute, though the points only change when a world is born. A refresh is one small query. */
  @Scheduled(fixedDelay = REFRESH_EVERY_MS, initialDelay = FIRST_REFRESH_MS)
  fun refreshScheduled() {
    if (boot.isComplete) {
      refresh()
    }
  }

  fun refresh() {
    val previous = legacies.findTopByEndedAtLessThanEqualOrderByEndedAtDesc(worldService.record.createdAt)
    points = Faction.entries.associateWith { previous?.advantageOf(it) ?: 0 }
  }

  @EventListener
  fun handleWorldRecreated(event: WorldRecreatedEvent) {
    points = emptyMap()
  }

  private companion object {
    const val REFRESH_EVERY_MS = 60_000L
    const val FIRST_REFRESH_MS = 5_000L
  }
}
