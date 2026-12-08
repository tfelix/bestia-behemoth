package net.bestia.zone.pantheon

import net.bestia.worldgen.core.Actor
import net.bestia.worldgen.core.ActorType
import net.bestia.zone.pantheon.persistence.RaisedIdol
import net.bestia.zone.pantheon.persistence.RaisedIdolRepository
import net.bestia.zone.pantheon.persistence.RaisedSanctuary
import net.bestia.zone.pantheon.persistence.RaisedSanctuaryRepository
import net.bestia.zone.persistence.afterCommit
import net.bestia.zone.world.WorldRecreatedEvent
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.util.concurrent.ConcurrentHashMap

/**
 * The fallen idols masters raised again. A shrine is a ruined town (a SETTLEMENT actor) or the sanctuary of a cult
 * that was stamped out (a SITE actor). Read on the tick whenever a chunk is served, so the rows are mirrored in
 * memory, loaded once.
 */
@Component
class RaisedIdols(
  private val repository: RaisedIdolRepository,
  private val sanctuaries: RaisedSanctuaryRepository,
  private val clock: Clock = Clock.systemUTC(),
) {

  private val raised = ConcurrentHashMap.newKeySet<Actor>()

  @Volatile
  private var loaded = false

  fun isRaised(shrine: Actor): Boolean {
    ensureLoaded()

    return shrine in raised
  }

  /** @return false when the idol stood already */
  @Transactional
  fun record(shrine: Actor): Boolean {
    if (isRaised(shrine)) return false

    when (shrine.type) {
      ActorType.SETTLEMENT -> repository.save(RaisedIdol(shrine.index, clock.instant()))
      ActorType.SITE -> sanctuaries.save(RaisedSanctuary(shrine.index, clock.instant()))
      else -> throw IllegalArgumentException("$shrine is no shrine")
    }
    afterCommit { raised += shrine }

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
      repository.findAll().forEach { raised += Actor(ActorType.SETTLEMENT, it.ruin) }
      sanctuaries.findAll().forEach { raised += Actor(ActorType.SITE, it.site) }
      loaded = true
    }
  }
}
