package net.bestia.zone.faction.skill

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.battle.LineOfSightService
import net.bestia.zone.battle.damage.Damage
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.casting.SkillContext
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/** Kindle (`skills.yml` FACTION_KINDLE), the Order of Chaos's rite: feeds a rift at its gate. */
@Component
class FactionKindle(losService: LineOfSightService) : RiftRite(losService) {

  override fun checkGate(world: World, gate: EntityId): OpError? {
    val tempered = world.get(gate, StatusEffects::class)?.hasEffect(StatusEffectId.RIFT_TEMPERED.id) == true
    return if (tempered) OpError.FACTION_RIFT_TEMPERED else null
  }

  override fun execute(ctx: SkillContext): Damage? {
    ctx.targetEntityId?.let { ctx.world.kindleRift(it) }
    return null
  }
}
