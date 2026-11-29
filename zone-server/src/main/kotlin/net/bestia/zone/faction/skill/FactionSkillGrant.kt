package net.bestia.zone.faction.skill

import net.bestia.worldgen.core.Faction
import net.bestia.zone.casting.SkillGrant
import net.bestia.zone.ecs.core.World
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.master.skill.OrderSkills
import net.bestia.zone.skill.SkillId
import net.bestia.zone.skill.SkillIds
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/** A sworn master holds the rank skills of its Order and rank. They are cast at level 1 and need no skill points. */
@Component
class FactionSkillGrant(
  private val skillIds: SkillIds,
  private val config: FactionConfig,
) : SkillGrant, OrderSkills {

  override fun grantedLevel(world: World, casterId: EntityId, skillId: Long): Int {
    return of(world, casterId)[skillId] ?: 0
  }

  override fun of(world: World, master: EntityId): Map<Long, Int> {
    val membership = world.get(master, FactionMembership::class) ?: return emptyMap()
    val faction = membership.faction ?: return emptyMap()
    val rank = config.rankFor(membership.rankPoints)

    return RANK_SKILLS
      .filter { (it.order == null || it.order == faction) && it.rank <= rank }
      .mapNotNull { skillIds[it.skill] }
      .associateWith { LEVEL }
  }

  /** A skill of one [order], or of every Order for null, from [rank] on. The table is factions.md#order-rank. */
  private data class RankSkill(val skill: SkillId, val order: Faction?, val rank: Int)

  private companion object {
    const val LEVEL = 1
    val RANK_SKILLS = listOf(
      RankSkill(SkillId.FACTION_KINDLE, Faction.CHAOS, rank = 1),
      RankSkill(SkillId.FACTION_TEMPER, Faction.CIRCLE, rank = 1),
      RankSkill(SkillId.FACTION_MEASURE, Faction.CIRCLE, rank = 2),
      RankSkill(SkillId.FACTION_SCENT_THE_WOUND, Faction.CHAOS, rank = 3),
      RankSkill(SkillId.FACTION_RALLY, order = null, rank = 3),
      RankSkill(SkillId.FACTION_UNBIND, Faction.CHAOS, rank = 4),
      RankSkill(SkillId.FACTION_BULWARK, Faction.ETERNITY, rank = 4),
    )
  }
}
