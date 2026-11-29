package net.bestia.zone.faction.skill

import net.bestia.worldgen.core.Faction
import net.bestia.zone.casting.SkillGrant
import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.master.skill.OrderSkills
import net.bestia.zone.skill.SkillId
import net.bestia.zone.skill.SkillIds
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/** A sworn master holds its Order's rites. They are cast at level 1 and need no skill points. */
@Component
class FactionSkillGrant(
  private val skillIds: SkillIds,
) : SkillGrant, OrderSkills {

  override fun grantedLevel(world: World, casterId: EntityId, skillId: Long): Int {
    return of(world, casterId)[skillId] ?: 0
  }

  override fun of(world: World, master: EntityId): Map<Long, Int> {
    val faction = world.get(master, FactionMembership::class)?.faction ?: return emptyMap()

    return RITES[faction].orEmpty().mapNotNull { skillIds[it] }.associateWith { LEVEL }
  }

  private companion object {
    const val LEVEL = 1
    val RITES = mapOf(
      Faction.CHAOS to listOf(SkillId.FACTION_KINDLE),
      Faction.CIRCLE to listOf(SkillId.FACTION_TEMPER),
    )
  }
}
