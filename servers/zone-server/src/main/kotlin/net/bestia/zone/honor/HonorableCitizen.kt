package net.bestia.zone.honor

import net.bestia.zone.account.persistence.LearnedSkillRepository
import net.bestia.zone.item.loot.PropertySpill
import net.bestia.zone.skill.SkillId
import net.bestia.zone.skill.SkillIds
import org.springframework.stereotype.Service

/**
 * The Trader's `M_HONORABLE_CITIZEN`: goods of its master that spill carry its level, so whoever takes them pays
 * [HonorEvents.stole]'s extra loss. The level is read when the goods spill, because the pickup runs on the tick,
 * which may not query the database, and the owner may be offline by then.
 */
@Service
class HonorableCitizen(
  private val skillIds: SkillIds,
  private val learnedSkills: LearnedSkillRepository,
) : PropertySpill.OwnerLevel {

  /** For a caller off the tick, whose master may be offline. */
  override fun levelOf(ownerMasterId: Long): Int {
    val id = skillIds[SkillId.M_HONORABLE_CITIZEN] ?: return 0
    return learnedSkills.findByMasterIdAndSkillId(ownerMasterId, id)?.level ?: 0
  }
}
