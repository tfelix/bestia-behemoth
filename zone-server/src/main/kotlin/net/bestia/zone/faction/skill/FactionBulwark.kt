package net.bestia.zone.faction.skill

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.battle.LineOfSightService
import net.bestia.zone.battle.damage.Damage
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.casting.SkillContext
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId
import net.bestia.zone.worldevent.rift.RiftBulwark
import org.springframework.stereotype.Component

/** Bulwark (`skills.yml` FACTION_BULWARK), Eternity's rank 4 skill: a rift's seal window stays open longer. */
@Component
class FactionBulwark(losService: LineOfSightService) : RiftRite(losService) {

  override val needsCharge: Boolean = false

  override fun checkGate(world: World, gate: EntityId): OpError? {
    val windowOpen = world.get(gate, StatusEffects::class)?.hasEffect(StatusEffectId.RIFT_SEAL_WINDOW.id) == true

    return when {
      !windowOpen -> OpError.FACTION_NO_SEAL_WINDOW
      world.has(gate, RiftBulwark::class) -> OpError.FACTION_SEAL_WINDOW_HELD
      else -> null
    }
  }

  override fun execute(ctx: SkillContext): Damage? {
    ctx.targetEntityId?.let { ctx.world.bulwarkRift(it) }
    return null
  }
}
