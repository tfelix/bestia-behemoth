package net.bestia.zone.worldevent.rift

import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.status.RemovalReason
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.battle.status.scripts.RiftTempered
import net.bestia.zone.casting.RiftTempering
import net.bestia.zone.ecs.core.World
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.mana.ManaField
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.worldevent.persistence.StoredRift
import net.bestia.zone.worldevent.persistence.StoredRift.Phase
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Component

/**
 * The Circle's Temper holds a rift still for 8 real hours: its stage and its collapse wait, and seal and Kindle
 * fail. The rift keeps when the stasis ends. Its gate carries it as a status, so a Dispel that beats the Temper's
 * Potency ends it early. On the tick; the rift system tends it in its deferred block.
 */
@Component
class RiftTempers(
  private val rifts: Rifts,
  private val field: ManaField,
  private val statusEffects: StatusEffectService,
  private val clock: BestiaClock,
  private val events: ApplicationEventPublisher,
) : RiftTempering {

  override fun temper(world: World, gate: EntityId, caster: EntityId, potency: Int): Boolean {
    val riftId = world.get(gate, RiftGate::class)?.riftId ?: return false
    val rift = rifts.active().firstOrNull { it.id == riftId && it.phase == Phase.OPEN } ?: return false
    val now = clock.now().absoluteSecond

    // Every rift's state moves under the field's lock, see RiftSystem.
    synchronized(field) {
      if (!rift.isTempered(now)) rift.nextTemperDeedSecond = now + bestiaSeconds(HOUR_SECONDS)
      rift.temperedUntilSecond = now + bestiaSeconds(RiftTempered.HOLD_SECONDS)
      rift.temperPotency = potency
      rift.tempers++
    }
    // Taken off first, so a renewal holds at the new Temper's Potency.
    statusEffects.removeEffect(world, gate, StatusEffectId.RIFT_TEMPERED.id, RemovalReason.CANCELLED)
    hold(world, gate, RiftTempered.HOLD_SECONDS, potency)

    val at = world.get(gate, Position::class)?.toVec3L()
    events.publishEvent(RiftTemperedEvent(rift.id, rift.provinceIndex, caster, at))
    return true
  }

  /** Ends a stasis that ran out or was dispelled, and tells every real hour it held. */
  fun tend(world: World, rift: StoredRift, gate: EntityId, now: Long) {
    if (rift.temperedUntilSecond == 0L) return

    val holds = world.get(gate, StatusEffects::class)?.hasEffect(StatusEffectId.RIFT_TEMPERED.id) == true
    if (!rift.isTempered(now) || !holds) {
      statusEffects.removeEffect(world, gate, StatusEffectId.RIFT_TEMPERED.id, RemovalReason.EXPIRED)
      rift.temperedUntilSecond = 0
      return
    }

    if (now >= rift.nextTemperDeedSecond) {
      rift.nextTemperDeedSecond += bestiaSeconds(HOUR_SECONDS)
      events.publishEvent(RiftTemperHeldEvent(rift.id, rift.provinceIndex))
    }
  }

  /** A gate put up again after a restart carries the stasis on for the time it has left. */
  fun dress(world: World, rift: StoredRift, gate: EntityId, now: Long) {
    if (!rift.isTempered(now)) return

    hold(world, gate, (rift.temperedUntilSecond - now) / clock.speedFactor, rift.temperPotency)
  }

  private fun hold(world: World, gate: EntityId, realSeconds: Double, potency: Int) {
    statusEffects.applyEffect(
      world, gate, StatusEffectId.RIFT_TEMPERED, level = 1, durationSeconds = realSeconds, potency = potency,
    )
  }

  private fun bestiaSeconds(realSeconds: Double): Long {
    return (realSeconds * clock.speedFactor).toLong()
  }

  private companion object {
    const val HOUR_SECONDS = 3600.0
  }
}
