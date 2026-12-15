package net.bestia.zone.faction.skill

import net.bestia.worldgen.core.Faction
import net.bestia.zone.casting.SkillGrant
import net.bestia.zone.ecs.core.World
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.faction.temple.TempleRegistry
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
  private val temples: TempleRegistry,
) : SkillGrant, OrderSkills {

  override fun grantedLevel(world: World, casterId: EntityId, skillId: Long): Int {
    return of(world, casterId)[skillId] ?: 0
  }

  override fun of(world: World, master: EntityId): Map<Long, Int> {
    val membership = world.get(master, FactionMembership::class) ?: return emptyMap()
    val faction = membership.faction ?: return emptyMap()
    val rank = config.rankFor(membership.rankPoints)
    // The rank-4 and rank-5 skills need the Order's citadel standing (factions.md#the-citadel).
    val topRank = if (temples.citadelStands(faction)) Int.MAX_VALUE else CITADEL_RANK - 1

    return RANK_SKILLS
      .filter { (it.order == null || it.order == faction) && it.rank <= minOf(rank, topRank) }
      .mapNotNull { skillIds[it.skill] }
      .associateWith { LEVEL }
  }

  /** A skill of one [order], or of every Order for null, from [rank] on. The table is factions.md#order-rank. */
  private data class RankSkill(val skill: SkillId, val order: Faction?, val rank: Int)

  private companion object {
    const val LEVEL = 1
    const val CITADEL_RANK = 4
    val RANK_SKILLS = listOf(
      RankSkill(SkillId.FACTION_KINDLE, Faction.CHAOS, rank = 1),
      RankSkill(SkillId.FACTION_TEMPER, Faction.CIRCLE, rank = 1),
      RankSkill(SkillId.FACTION_MEASURE, Faction.CIRCLE, rank = 2),
      RankSkill(SkillId.FACTION_SCENT_THE_WOUND, Faction.CHAOS, rank = 3),
      RankSkill(SkillId.FACTION_RALLY, order = null, rank = 3),
      RankSkill(SkillId.FACTION_UNBIND, Faction.CHAOS, rank = 4),
      RankSkill(SkillId.FACTION_BULWARK, Faction.ETERNITY, rank = 4),
      RankSkill(SkillId.FACTION_TEMPLE_ROAD, order = null, rank = 2),
      RankSkill(SkillId.FACTION_FLUX_RITE, Faction.CHAOS, rank = 2),
      RankSkill(SkillId.FACTION_QUIET_RITE, Faction.ETERNITY, rank = 2),
      RankSkill(SkillId.FACTION_COUNTERWEIGHT, Faction.CIRCLE, rank = 3),
      RankSkill(SkillId.FACTION_READ_THE_FLUX, order = null, rank = 1),
      RankSkill(SkillId.FACTION_VIGIL, Faction.ETERNITY, rank = 3),
      RankSkill(SkillId.FACTION_WORLD_GAUGE, order = null, rank = 4),
      RankSkill(SkillId.FACTION_TRUE_HOUR, Faction.CIRCLE, rank = 4),
      RankSkill(SkillId.FACTION_RAISE_A_WARD, Faction.ETERNITY, rank = 1),
      RankSkill(SkillId.FACTION_QUICKEN_THE_SEED, Faction.CHAOS, rank = 5),
      RankSkill(SkillId.FACTION_SEAL_THE_SEED, Faction.ETERNITY, rank = 5),
      RankSkill(SkillId.FACTION_HOLD_THE_SEED, Faction.CIRCLE, rank = 5),
    )
  }
}
