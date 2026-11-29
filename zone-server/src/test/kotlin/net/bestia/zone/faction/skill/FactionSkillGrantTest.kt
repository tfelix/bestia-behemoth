package net.bestia.zone.faction.skill

import net.bestia.worldgen.core.Faction
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.skill.SkillId
import net.bestia.zone.skill.skillIdsOf
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class FactionSkillGrantTest {

  private val world = testWorld()
  private val sut = FactionSkillGrant(
    skillIdsOf(
      SkillId.FACTION_KINDLE to KINDLE,
      SkillId.FACTION_TEMPER to TEMPER,
    ),
    FactionConfig(rankPoints = listOf(0, 50, 200, 600, 1500)),
  )

  @Test
  fun `a new member of Chaos holds Kindle, others do not`() {
    val chaos = member(Faction.CHAOS)
    val eternity = member(Faction.ETERNITY)
    val unsworn = world.createEntity { }

    assertEquals(mapOf(KINDLE to 1), sut.of(world, chaos))
    assertEquals(1, sut.grantedLevel(world, chaos, KINDLE))
    assertEquals(0, sut.grantedLevel(world, eternity, KINDLE))
    assertEquals(emptyMap(), sut.of(world, unsworn))
  }

  @Test
  fun `a new member of the Circle holds Temper`() {
    assertEquals(mapOf(TEMPER to 1), sut.of(world, member(Faction.CIRCLE)))
  }

  private fun member(faction: Faction, rankPoints: Long = 0): EntityId {
    return world.createEntity { id -> add(id, FactionMembership(faction, rankPoints = rankPoints)) }
  }

  private companion object {
    const val KINDLE = 1500L
    const val TEMPER = 1501L
  }
}
