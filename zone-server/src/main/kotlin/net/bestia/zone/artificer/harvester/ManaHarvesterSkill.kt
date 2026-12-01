package net.bestia.zone.artificer.harvester

import net.bestia.zone.skill.SkillId
import net.bestia.zone.skill.SkillIds
import net.bestia.zone.skill.ecs.KnownSkills
import org.springframework.stereotype.Service

/** A master's level in Mana Harvester, and how many harvesters it lets them run. */
@Service
class ManaHarvesterSkill(
  private val skillIds: SkillIds,
) {

  fun levelOf(known: KnownSkills?): Int {
    val id = skillIds[SkillId.M_MANA_HARVESTER] ?: return 0

    return known?.levelOf(id) ?: 0
  }

  companion object {
    /** One harvester at level 1, and one more at 4, 7 and 10. 0 for a master who never learned the skill. */
    fun harvestersAllowedAt(level: Int): Int = if (level <= 0) 0 else 1 + (level - 1) / 3
  }
}
