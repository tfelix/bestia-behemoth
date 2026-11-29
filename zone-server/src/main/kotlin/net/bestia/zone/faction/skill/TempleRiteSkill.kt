package net.bestia.zone.faction.skill

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.battle.damage.Damage
import net.bestia.zone.casting.RitualBoost
import net.bestia.zone.casting.SkillContext
import net.bestia.zone.casting.SkillStrategy
import net.bestia.zone.casting.TempleRite
import net.bestia.zone.ecs.core.World
import net.bestia.zone.faction.temple.TempleSites
import net.bestia.zone.util.EntityId

/** A rite held at the Order's own temple with the charge of a ritual, which moves the province's mana. */
abstract class TempleRiteSkill(
  private val sites: TempleSites,
  private val rite: TempleRite,
) : SkillStrategy {

  /** Asked early so the player does not wait out the cast bar for nothing; resolution asks again. */
  override fun checkCastStart(world: World, casterId: EntityId, skillLevel: Int, args: List<Long>): OpError? {
    return when {
      RitualBoost.heldBy(world, casterId) == null -> OpError.FACTION_RITE_NEEDS_CHARGE
      sites.ownTempleAt(world, casterId) == null -> OpError.TEMPLE_NOT_NEAR
      else -> null
    }
  }

  override fun isCastPossible(ctx: SkillContext): Boolean {
    return ctx.ritual != null
  }

  override fun execute(ctx: SkillContext): Damage? {
    ctx.world.holdTempleRite(rite)
    return null
  }
}
