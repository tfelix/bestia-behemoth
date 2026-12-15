package net.bestia.zone.worldevent.rift

import net.bestia.zone.casting.RiftKindling
import net.bestia.zone.ecs.core.World
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.mana.ManaField
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.worldevent.persistence.StoredRift.Phase
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Component

/**
 * Kindle feeds a rift and moves its clock on: it reaches its next stages and its collapse sooner. Kindled during
 * the seal window, it can collapse before anybody seals it.
 */
@Component
class RiftKindles(
  private val rifts: Rifts,
  private val field: ManaField,
  private val config: RiftConfig,
  private val clock: BestiaClock,
  private val events: ApplicationEventPublisher,
) : RiftKindling {

  override fun kindle(world: World, gate: EntityId, caster: EntityId): Boolean {
    val riftId = world.get(gate, RiftGate::class)?.riftId ?: return false
    val rift = rifts.active().firstOrNull { it.id == riftId && it.phase == Phase.OPEN } ?: return false
    if (rift.isTempered(clock.now().absoluteSecond)) return false

    val ahead = (config.kindleRealMinutes * 60 * clock.speedFactor).toLong()
    // Every rift's state moves under the field's lock, see RiftSystem.
    synchronized(field) {
      rift.reservoir += rift.reservoir * config.kindleShare
      rift.opensAtSecond -= ahead
      rift.collapsesAtSecond -= ahead
      rift.kindles++
    }

    val at = world.get(gate, Position::class)?.toVec3L()
    events.publishEvent(RiftKindledEvent(rift.id, rift.provinceIndex, caster, at))
    return true
  }
}
