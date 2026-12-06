package net.bestia.zone.faction.skill

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.casting.RiftSeedRites
import net.bestia.zone.casting.RitualBoost
import net.bestia.zone.casting.SkillContext
import net.bestia.zone.casting.SkillStrategy
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId

/** An Order's rank-5 rite at a rift seed: cast where the caster stands, near the seed, with the charge of a ritual. */
abstract class SeedRite(private val seeds: RiftSeedRites) : SkillStrategy {

  /** Asked early so the player does not wait out the cast bar for nothing; the rite asks again when it resolves. */
  override fun checkCastStart(world: World, casterId: EntityId, skillLevel: Int, args: List<Long>): OpError? {
    return when {
      RitualBoost.heldBy(world, casterId) == null -> OpError.FACTION_RITE_NEEDS_CHARGE
      !seeds.seedNear(world, casterId) -> OpError.FACTION_NO_RIFT_SEED
      else -> null
    }
  }

  override fun isCastPossible(ctx: SkillContext): Boolean {
    return ctx.ritual != null
  }
}
