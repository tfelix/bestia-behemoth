package net.bestia.zone.worldevent.rift

import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.casting.RiftBulwarking
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.worldevent.persistence.StoredRift.Phase
import org.springframework.stereotype.Component

/** Bulwark gives Eternity more time to seal a rift: its seal window stays open longer, once per window. */
@Component
class RiftBulwarks(
  private val rifts: Rifts,
  private val config: RiftConfig,
  private val clock: BestiaClock,
) : RiftBulwarking {

  override fun bulwark(world: World, gate: EntityId, caster: EntityId): Boolean {
    val riftId = world.get(gate, RiftGate::class)?.riftId ?: return false
    val now = clock.now().absoluteSecond
    val rift = rifts.active().firstOrNull { it.id == riftId && it.phase == Phase.OPEN } ?: return false
    val window = world.get(gate, StatusEffects::class)?.activeEffects?.firstOrNull {
      it.definitionId == StatusEffectId.RIFT_SEAL_WINDOW.id
    }
    if (window == null || rift.sealWindowEndsAtSecond <= now || world.has(gate, RiftBulwark::class)) {
      return false
    }

    val realSeconds = config.bulwarkRealMinutes * 60
    // The rift counts the window in Bestia seconds, the status on the gate in real ones. Both must end together.
    rift.sealWindowEndsAtSecond += (realSeconds * clock.speedFactor).toLong()
    window.remainingSeconds += realSeconds.toFloat()
    world.add(gate, RiftBulwark(caster))
    return true
  }
}
