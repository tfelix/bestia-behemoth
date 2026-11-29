package net.bestia.zone.faction.deed

import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.worldevent.rift.RiftCollapsedEvent
import net.bestia.zone.worldevent.rift.RiftKindledEvent
import net.bestia.zone.worldevent.rift.RiftSealedEvent
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component

/**
 * Eternity seals rifts and Chaos kindles them. Anybody may seal a rift, but only a sworn member earns the deed. A
 * seal leaves a seal stone, which is a second deed. Rival deeds at one rift open a war zone around its gate.
 */
@Component
class RiftDeeds(
  private val deeds: FactionDeeds,
  private val world: WorldView,
) {

  @EventListener
  fun onSealed(event: RiftSealedEvent) {
    val sealer = event.sealerEntityId ?: return
    val site = event.at?.let { DeedSite(siteKey(event.riftId), it) }
    world.post {
      deeds.record(this, sealer, FactionDeed.RIFT_SEALED, event.provinceIndex, site)
      if (site != null) deeds.record(this, sealer, FactionDeed.STORE_RAISED, event.provinceIndex)
    }
  }

  @EventListener
  fun onKindled(event: RiftKindledEvent) {
    val site = event.at?.let { DeedSite(siteKey(event.riftId), it) }
    world.post { deeds.record(this, event.kindlerEntityId, FactionDeed.RIFT_KINDLED, event.provinceIndex, site) }
  }

  @EventListener
  fun onCollapsed(event: RiftCollapsedEvent) {
    if (event.kindles > 0) {
      deeds.credit(FactionDeed.KINDLED_RIFT_COLLAPSED, event.provinceIndex)
    }
  }

  private fun siteKey(riftId: Long): String {
    return "rift:$riftId"
  }
}
