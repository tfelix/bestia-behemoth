package net.bestia.zone.bestia.persistence

import net.bestia.zone.skill.persistence.SkillMechanics
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query

interface BestiaSkillRepository : JpaRepository<BestiaSkill, Long> {

  fun findAllByBestiaId(bestiaId: Long): List<BestiaSkill>

  @Query("select new net.bestia.zone.bestia.persistence.LearnedSkill(s.bestia.id, s.skill.id, s.requiredLevel, s.active, s.skill.range, s.skill.aoeRadius, s.skill.mechanics) from BestiaSkill s")
  fun findAllLearned(): List<LearnedSkill>
}

/**
 * One learnset row as plain values, safe to keep after the session that loaded it is gone. [active] and [reach] are
 * what the wild AI needs to fight with the skill, see [BestiaSkill.active].
 */
data class LearnedSkill(
  val bestiaId: Long,
  val skillId: Long,
  val requiredLevel: Int,
  val active: Boolean = false,
  val range: Int? = null,
  val aoeRadius: Double? = null,
  val mechanics: SkillMechanics = SkillMechanics.NONE,
) {

  /** How near a target has to be. A burst or a shout around the caster hits nobody further off than its own radius. */
  val reach: Long
    get() {
      val ownRadius = aoeRadius?.toLong() ?: mechanics.reach.toLong()

      return if (mechanics.selfCentred && ownRadius > 0) ownRadius else (range ?: 1).toLong()
    }
}
