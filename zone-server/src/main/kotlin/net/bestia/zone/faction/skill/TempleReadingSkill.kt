package net.bestia.zone.faction.skill

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.battle.damage.Damage
import net.bestia.zone.casting.SkillContext
import net.bestia.zone.casting.SkillStrategy
import net.bestia.zone.casting.SkillWorld
import net.bestia.zone.ecs.core.World
import net.bestia.zone.faction.temple.TempleSites
import net.bestia.zone.util.EntityId

/**
 * A reading rank skill. [where] says where it is cast: at a temple of the caster's Order, only at its citadel, or
 * anywhere.
 */
abstract class TempleReadingSkill(
  private val sites: TempleSites,
  private val where: Where,
) : SkillStrategy {

  enum class Where { TEMPLE, CITADEL, ANYWHERE }

  override fun checkCastStart(world: World, casterId: EntityId, skillLevel: Int, args: List<Long>): OpError? {
    return when (where) {
      Where.TEMPLE -> OpError.TEMPLE_NOT_NEAR.takeIf { sites.ownTempleAt(world, casterId) == null }
      Where.CITADEL -> OpError.TEMPLE_NOT_NEAR.takeIf { sites.ownTempleAt(world, casterId, citadelOnly = true) == null }
      Where.ANYWHERE -> null
    }
  }

  override fun isCastPossible(ctx: SkillContext): Boolean {
    return true
  }

  override fun execute(ctx: SkillContext): Damage? {
    read(ctx.world)
    return null
  }

  protected abstract fun read(world: SkillWorld)
}
