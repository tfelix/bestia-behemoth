package net.bestia.zone.pantheon

import net.bestia.zone.pantheon.persistence.RaisedIdol
import net.bestia.zone.pantheon.persistence.RaisedIdolRepository
import net.bestia.zone.persistence.afterCommit
import net.bestia.zone.world.WorldRecreatedEvent
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.util.concurrent.ConcurrentHashMap

/**
 * The ruins whose fallen idol masters raised again. Read on the tick whenever a chunk is served, so the rows are
 * mirrored in memory, loaded once.
 */
@Component
class RaisedIdols(
  private val repository: RaisedIdolRepository,
  private val clock: Clock = Clock.systemUTC(),
) {

  private val raised = ConcurrentHashMap.newKeySet<Int>()

  @Volatile
  private var loaded = false

  fun isRaised(ruin: Int): Boolean {
    ensureLoaded()

    return ruin in raised
  }

  /** @return false when the idol stood already */
  @Transactional
  fun record(ruin: Int): Boolean {
    if (isRaised(ruin)) return false

    repository.save(RaisedIdol(ruin, clock.instant()))
    afterCommit { raised += ruin }

    return true
  }

  /** The rows of the old world are wiped by [TempleWipe]; its idols fell with it. */
  @EventListener
  fun handleWorldRecreated(event: WorldRecreatedEvent) {
    raised.clear()
    loaded = false
  }

  private fun ensureLoaded() {
    if (loaded) return
    synchronized(this) {
      if (loaded) return
      repository.findAll().forEach { raised += it.ruin }
      loaded = true
    }
  }
}
