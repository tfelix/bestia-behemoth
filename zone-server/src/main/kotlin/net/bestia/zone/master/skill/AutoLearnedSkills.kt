package net.bestia.zone.master.skill

import net.bestia.zone.casting.SkillGrant
import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.skill.ecs.KnownSkills
import net.bestia.zone.skill.tree.MasterSkillTreeNode
import net.bestia.zone.skill.tree.MasterSkillTreeRegistry
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * The tree nodes marked `autoLearned`: a master knows one at level 1 as soon as its prerequisites are met, without
 * spending a point. The level is worked out from the prerequisites every time and never saved, so a respec takes
 * it away with them.
 */
@Component
class AutoLearnedSkills(
  private val tree: MasterSkillTreeRegistry,
) : SkillGrant {

  override fun grantedLevel(world: World, casterId: EntityId, skillId: Long): Int {
    val node = tree.findBySkillId(skillId)?.takeIf { it.autoLearned } ?: return 0
    if (!world.has(casterId, Master::class)) return 0
    val levels = world.get(casterId, KnownSkills::class)?.levels().orEmpty()

    return levelOf(node, levels)
  }

  companion object {

    /** The level a master with the invested [levels] knows [node] at: its only level once it is reached. */
    fun levelOf(node: MasterSkillTreeNode, levels: Map<Long, Int>): Int {
      if (!node.autoLearned) return levels[node.skillId] ?: 0
      val isReached = node.prerequisites.all { (levels[it.prerequisiteSkillId] ?: 0) >= it.requiredLevel }

      return if (isReached) node.maxLevel else 0
    }
  }
}
