package net.bestia.zone.faction.skill

import io.mockk.every
import io.mockk.mockk
import net.bestia.worldgen.core.Faction
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.faction.temple.TempleRegistry
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.skill.SkillId
import net.bestia.zone.skill.skillIdsOf
import net.bestia.zone.util.EntityId
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class FactionSkillGrantTest {

  private val world = testWorld()
  private var citadels = setOf(Faction.CHAOS, Faction.ETERNITY)
  private val temples = mockk<TempleRegistry> { every { citadelStands(any()) } answers { firstArg<Faction>() in citadels } }
  private val sut = FactionSkillGrant(
    skillIdsOf(
      SkillId.FACTION_KINDLE to KINDLE,
      SkillId.FACTION_TEMPER to TEMPER,
      SkillId.FACTION_MEASURE to MEASURE,
      SkillId.FACTION_SCENT_THE_WOUND to SCENT,
      SkillId.FACTION_RALLY to RALLY,
      SkillId.FACTION_UNBIND to UNBIND,
      SkillId.FACTION_BULWARK to BULWARK,
    ),
    FactionConfig(rankPoints = listOf(0, 50, 200, 600, 1500)),
    temples,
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

  @Test
  fun `a higher rank unlocks the Order's rank skills and the ones every Order has`() {
    assertEquals(setOf(TEMPER, MEASURE), sut.of(world, member(Faction.CIRCLE, rankPoints = 50)).keys)
    assertEquals(setOf(TEMPER, MEASURE, RALLY), sut.of(world, member(Faction.CIRCLE, rankPoints = 200)).keys)
    assertEquals(setOf(KINDLE, SCENT, RALLY), sut.of(world, member(Faction.CHAOS, rankPoints = 200)).keys)
    assertEquals(setOf(RALLY), sut.of(world, member(Faction.ETERNITY, rankPoints = 200)).keys)
    assertEquals(setOf(KINDLE, SCENT, RALLY, UNBIND), sut.of(world, member(Faction.CHAOS, rankPoints = 600)).keys)
    assertEquals(setOf(RALLY, BULWARK), sut.of(world, member(Faction.ETERNITY, rankPoints = 600)).keys)
  }

  @Test
  fun `the rank-4 skills need the Order's citadel standing`() {
    citadels = emptySet()

    assertEquals(setOf(KINDLE, SCENT, RALLY), sut.of(world, member(Faction.CHAOS, rankPoints = 600)).keys)
  }

  private fun member(faction: Faction, rankPoints: Long = 0): EntityId {
    return world.createEntity { id -> add(id, FactionMembership(faction, rankPoints = rankPoints)) }
  }

  private companion object {
    const val KINDLE = 1500L
    const val TEMPER = 1501L
    const val MEASURE = 1502L
    const val SCENT = 1503L
    const val RALLY = 1504L
    const val UNBIND = 1505L
    const val BULWARK = 1506L
  }
}
