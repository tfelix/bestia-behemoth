package net.bestia.zone.cartography.chart

import net.bestia.zone.casting.SkillGrant
import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.skill.SkillId
import net.bestia.zone.skill.SkillIds
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * Merge Charts, which every master knows without learning it. It sits in no tree, so the Skills window never
 * lists it: using a chart is the way to it.
 */
@Component
class EveryMasterSkills(
  private val skillIds: SkillIds,
) : SkillGrant {

  override fun grantedLevel(world: World, casterId: EntityId, skillId: Long): Int {
    if (skillId != skillIds[SkillId.M_MERGE_CHARTS]) return 0

    return if (world.has(casterId, Master::class)) 1 else 0
  }
}
