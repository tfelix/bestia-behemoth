package net.bestia.zone.master.skill

import net.bestia.protocol.SkillListSMSGProto
import net.bestia.protocol.StateBatchSmsgProto
import net.bestia.zone.casting.SkillLevelCost
import net.bestia.zone.message.EntitySMSG

data class SkillListSMSG(
  override val entityId: Long,
  val skills: List<SkillListEntry>
) : EntitySMSG {

  override fun writeTo(update: StateBatchSmsgProto.EntityUpdate.Builder) {
    val protoSkills = skills.map { skill ->
      SkillListSMSGProto.SkillListEntry.newBuilder()
        .setSkillId(skill.skillId)
        .setLevel(skill.level)
        .setPotencyBand(skill.potencyBand)
        .setTemporary(skill.temporary)
        .setFromEssence(skill.fromEssence)
        .setFromOrder(skill.fromOrder)
        .addAllLevelCosts(skill.levelCosts.map(::toProto))
        .build()
    }

    val skillListComponent = SkillListSMSGProto.SkillListSMSG.newBuilder()
      .addAllSkills(protoSkills)
      .build()

    update.addComponents(StateBatchSmsgProto.ComponentDelta.newBuilder().setSkillList(skillListComponent))
  }

  private fun toProto(cost: SkillLevelCost): SkillListSMSGProto.SkillLevelCost {
    val proto = SkillListSMSGProto.SkillLevelCost.newBuilder()
      .setManaCost(cost.manaCost)
      .setStaminaCost(cost.staminaCost)
      .setCooldownSeconds(cost.cooldownSeconds)
      .setCastTimeSeconds(cost.castTimeSeconds)
      .setRangeTiles(cost.rangeTiles.toInt())
    cost.area?.let { proto.setArea(it.toProto()) }

    return proto.build()
  }

  data class SkillListEntry(
    val skillId: Long,
    val level: Int,
    /** [net.bestia.zone.battle.potency.Potency.Band] ordinal + 1 for a learned skill, 0 otherwise. */
    val potencyBand: Int = 0,
    /** Held for one cast, like a Plagiarism copy, rather than learned. */
    val temporary: Boolean = false,
    /** Granted by a worn Learned Trick essence, for as long as it is worn. */
    val fromEssence: Boolean = false,
    /** Held by the master's Order while it stays sworn. */
    val fromOrder: Boolean = false,
    /** Lv. 1 first; empty unless the skill's script prices its levels differently, see [net.bestia.zone.casting.SkillLevelCostTable]. */
    val levelCosts: List<SkillLevelCost> = emptyList(),
  )
}
