package net.bestia.zone.entity.observe

import net.bestia.zone.ecs.core.World
import org.springframework.stereotype.Component

/**
 * Where a deed is reported. Whoever sees a deed happen tells this, not the observers: most observers need the
 * master behind the actor, and with several nodes that master may be simulated elsewhere. One place to
 * report to is one place that can send the deed there.
 */
@Component
class Deeds(private val observers: List<DeedObserver>) {

  /** False when a report would reach nobody, for a caller that would otherwise prepare one for nothing. */
  val areHeard: Boolean = observers.isNotEmpty()

  /** On the tick. The observers hear it in their Spring order. */
  fun report(world: World, deed: DeedFact) {
    observers.forEach { it.onDeed(world, deed) }
  }

  companion object {
    /** For a caller built by hand in a test that reports to nobody. */
    val NONE = Deeds(emptyList())
  }
}
