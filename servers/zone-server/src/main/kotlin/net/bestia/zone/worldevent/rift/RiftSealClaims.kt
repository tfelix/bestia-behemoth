package net.bestia.zone.worldevent.rift

import net.bestia.zone.casting.DispelWitness
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/** Notes the caster of a Dispel on a rift gate. The rift seals on its next step, see [RiftSeals]. */
@Component
class RiftSealClaims : DispelWitness {

  override fun lifted(world: World, target: EntityId, caster: EntityId) {
    if (world.has(target, RiftGate::class)) {
      world.add(target, RiftSealer(caster))
    }
  }
}
