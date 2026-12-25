package net.bestia.zone.metrics

import org.springframework.stereotype.Component
import java.time.Duration

/** When the tick loop last showed a sign of life. The process can look well from outside while the world stands still. */
@Component
class TickPulse(private val nanoTime: () -> Long = System::nanoTime) {

  /** Null while no loop runs: before the world is loaded, and once the zone stops it. */
  @Volatile
  private var lastBeat: Long? = null

  fun beat() {
    lastBeat = nanoTime()
  }

  fun rest() {
    lastBeat = null
  }

  /** How long the loop has been silent. A loop that died stays silent. */
  fun silence(): Duration {
    val beat = lastBeat ?: return Duration.ZERO
    return Duration.ofNanos(nanoTime() - beat)
  }

  fun isStuck(): Boolean {
    return silence() >= STUCK_AFTER
  }

  companion object {
    val STUCK_AFTER: Duration = Duration.ofSeconds(30)
  }
}
