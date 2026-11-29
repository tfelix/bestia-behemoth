package net.bestia.zone.faction.skill

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.battle.damage.Damage
import net.bestia.zone.casting.SkillContext
import net.bestia.zone.casting.SkillStrategy
import net.bestia.zone.ecs.core.World
import net.bestia.zone.faction.temple.TempleRegistry
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/** Temple Road (`skills.yml` FACTION_TEMPLE_ROAD), every Order's rank 2 skill: back to the Order's nearest temple. */
@Component
class FactionTempleRoad(
  private val temples: TempleRegistry,
) : SkillStrategy {

  override fun checkCastStart(world: World, casterId: EntityId, skillLevel: Int, args: List<Long>): OpError? {
    val faction = world.get(casterId, FactionMembership::class)?.faction ?: return OpError.FACTION_NOT_SWORN

    return if (temples.all().none { it.standing && it.faction == faction }) OpError.TEMPLE_NONE else null
  }

  override fun isCastPossible(ctx: SkillContext): Boolean {
    return true
  }

  override fun execute(ctx: SkillContext): Damage? {
    ctx.world.walkTempleRoad()
    return null
  }
}
