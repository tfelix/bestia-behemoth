package net.bestia.zone.doomsday.withering

import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

/** What every node does for the Withering, whichever node directs the world. Off the tick. */
@Component
class WitheringUpkeep(
  private val shared: SharedCorruption,
) {

  @Scheduled(fixedDelay = RUN_EVERY_MS, initialDelay = RUN_EVERY_MS)
  fun run() {
    shared.exchange()
  }

  private companion object {
    const val RUN_EVERY_MS = 30_000L
  }
}
