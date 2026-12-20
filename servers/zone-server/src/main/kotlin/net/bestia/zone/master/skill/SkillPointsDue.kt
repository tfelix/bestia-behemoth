package net.bestia.zone.master.skill

/** Skill points a player spends on its master from another node, where it drives a bestia. */
class SkillPointsDue(val accountId: Long, val investments: List<SkillPointInvestment>)
