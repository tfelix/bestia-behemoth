package net.bestia.zone.faction.deed

import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.worldevent.rift.RiftCollapsedEvent
import net.bestia.zone.worldevent.rift.RiftKindledEvent
import net.bestia.zone.worldevent.rift.RiftSealedEvent
import net.bestia.zone.worldevent.rift.RiftSeedHeldEvent
import net.bestia.zone.worldevent.rift.RiftSeedHoldHeldEvent
import net.bestia.zone.worldevent.rift.RiftSeedQuickenedEvent
import net.bestia.zone.worldevent.rift.RiftSeedSealedEvent
import net.bestia.zone.worldevent.rift.RiftTemperHeldEvent
import net.bestia.zone.worldevent.rift.RiftTemperedEvent
import net.bestia.zone.worldevent.rift.SealStoneBrokenEvent
import net.bestia.zone.worldevent.ward.WardEmptiedEvent
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component

/**
 * Eternity seals rifts, Chaos kindles them and the Circle tempers them, and each does the same one step earlier at a
 * rift seed. Eternity also empties its ward pillars. Anybody may seal a rift, but only a sworn member earns the deed.
 * A seal leaves a seal stone, which is a second deed, and Chaos earns one for breaking it or a ward pillar.
 * Rival deeds at one rift or one stone open a war zone around it.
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
      event.at?.let { deeds.record(this, sealer, FactionDeed.STORE_RAISED, event.provinceIndex, stoneSite(it)) }
    }
  }

  @EventListener
  fun onKindled(event: RiftKindledEvent) {
    val site = event.at?.let { DeedSite(siteKey(event.riftId), it) }
    world.post { deeds.record(this, event.kindlerEntityId, FactionDeed.RIFT_KINDLED, event.provinceIndex, site) }
  }

  /** The Temper itself is its first hour, so the master who cast it earns that one. */
  @EventListener
  fun onTempered(event: RiftTemperedEvent) {
    val site = event.at?.let { DeedSite(siteKey(event.riftId), it) }
    world.post { deeds.record(this, event.tempererEntityId, FactionDeed.RIFT_TEMPERED, event.provinceIndex, site) }
  }

  @EventListener
  fun onTemperHeld(event: RiftTemperHeldEvent) {
    deeds.creditContested(FactionDeed.RIFT_TEMPERED, event.provinceIndex)
  }

  @EventListener
  fun onCollapsed(event: RiftCollapsedEvent) {
    if (event.kindles > 0) {
      deeds.credit(FactionDeed.KINDLED_RIFT_COLLAPSED, event.provinceIndex)
    }
  }

  @EventListener
  fun onSeedQuickened(event: RiftSeedQuickenedEvent) {
    val site = event.at?.let { DeedSite(siteKey(event.riftId), it) }
    world.post { deeds.record(this, event.casterEntityId, FactionDeed.SEED_QUICKENED, event.provinceIndex, site) }
  }

  /** Like a sealed rift: the seal is one deed and the stone it leaves a second. */
  @EventListener
  fun onSeedSealed(event: RiftSeedSealedEvent) {
    world.post {
      val site = DeedSite(siteKey(event.riftId), event.stoneAt)
      deeds.record(this, event.casterEntityId, FactionDeed.SEED_SEALED, event.provinceIndex, site)
      deeds.record(this, event.casterEntityId, FactionDeed.STORE_RAISED, event.provinceIndex, stoneSite(event.stoneAt))
    }
  }

  /** As a Temper: the hold is its first hour, and every further hour is the Order's. */
  @EventListener
  fun onSeedHeld(event: RiftSeedHeldEvent) {
    val site = event.at?.let { DeedSite(siteKey(event.riftId), it) }
    world.post { deeds.record(this, event.casterEntityId, FactionDeed.SEED_HELD, event.provinceIndex, site) }
  }

  @EventListener
  fun onSeedHoldHeld(event: RiftSeedHoldHeldEvent) {
    deeds.creditContested(FactionDeed.SEED_HELD, event.provinceIndex)
  }

  @EventListener
  fun onWardEmptied(event: WardEmptiedEvent) {
    world.post { deeds.record(this, event.emptierEntityId, FactionDeed.WARD_EMPTIED, event.provinceIndex) }
  }

  @EventListener
  fun onStoneBroken(event: SealStoneBrokenEvent) {
    world.post { deeds.record(this, event.breakerEntityId, FactionDeed.STORE_BROKEN, event.provinceIndex, stoneSite(event.at)) }
  }

  /** The stone stands where the gate stood, so the seal and the stone are one site for a war zone. */
  private fun stoneSite(at: Vec3L): DeedSite {
    return DeedSite("stone:${at.x}:${at.y}:${at.z}", at)
  }

  private fun siteKey(riftId: Long): String {
    return "rift:$riftId"
  }
}
