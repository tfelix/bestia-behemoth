package net.bestia.zone.faction.deed

import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.worldevent.rift.RiftSealedEvent
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component

/** Anybody may seal a rift, but only a sworn member of Eternity earns the deed for it. */
@Component
class RiftSealDeeds(
  private val deeds: FactionDeeds,
  private val world: WorldView,
) {

  @EventListener
  fun onSealed(event: RiftSealedEvent) {
    val sealer = event.sealerEntityId ?: return
    world.post { deeds.record(this, sealer, FactionDeed.RIFT_SEALED, event.provinceIndex) }
  }
}
