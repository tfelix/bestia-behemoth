package net.bestia.zone.questgen.cult

import net.bestia.worldgen.core.ActorType
import net.bestia.worldgen.core.EventKind
import net.bestia.zone.chronicle.LivingChronicle
import net.bestia.zone.chronicle.WorldFactRecordedEvent
import net.bestia.zone.persistence.afterCommit
import net.bestia.zone.world.WorldRecreatedEvent
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap

/**
 * What play made of the persecuted cults: sheltered by a master, so it spreads again, or exposed and wiped out.
 * Asked on the tick by every talk to a hidden family, so the facts are mirrored in memory, loaded once.
 */
@Component
class CultFates(private val chronicle: LivingChronicle) {

  enum class Fate { SHELTERED, WIPED_OUT }

  private val fates = ConcurrentHashMap<Int, Fate>()

  @Volatile
  private var loaded = false

  /** Null while nobody decided the cult's fate. */
  fun of(cult: Int): Fate? {
    ensureLoaded()

    return fates[cult]
  }

  @EventListener
  fun onWorldFact(event: WorldFactRecordedEvent) {
    val cult = event.actors.first().takeIf { it.type == ActorType.CULT }?.index ?: return
    val fate = FATE_OF[event.kind] ?: return

    afterCommit { fates[cult] = fate }
  }

  @EventListener
  fun handleWorldRecreated(event: WorldRecreatedEvent) {
    fates.clear()
    loaded = false
  }

  private fun ensureLoaded() {
    if (loaded) return
    synchronized(this) {
      if (loaded) return
      chronicle.lastOf(ActorType.CULT, FATE_OF.keys).forEach { (cult, kind) -> fates[cult] = FATE_OF.getValue(kind) }
      loaded = true
    }
  }

  companion object {
    val FATE_OF = mapOf(EventKind.CULT_SPREAD to Fate.SHELTERED, EventKind.CULT_WIPED_OUT to Fate.WIPED_OUT)
  }
}
