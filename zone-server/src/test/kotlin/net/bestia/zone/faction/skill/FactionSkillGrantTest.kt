package net.bestia.zone.faction.skill

import net.bestia.worldgen.core.Faction
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.skill.SkillId
import net.bestia.zone.skill.skillIdsOf
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class FactionSkillGrantTest {

  private val world = testWorld()
  private val sut = FactionSkillGrant(skillIdsOf(SkillId.FACTION_KINDLE to KINDLE, SkillId.FACTION_TEMPER to TEMPER))

  @Test
  fun `a master sworn to Chaos holds Kindle, others do not`() {
    val chaos = world.createEntity { id -> add(id, FactionMembership(Faction.CHAOS)) }
    val eternity = world.createEntity { id -> add(id, FactionMembership(Faction.ETERNITY)) }
    val unsworn = world.createEntity { }

    assertEquals(mapOf(KINDLE to 1), sut.of(world, chaos))
    assertEquals(1, sut.grantedLevel(world, chaos, KINDLE))
    assertEquals(0, sut.grantedLevel(world, eternity, KINDLE))
    assertEquals(emptyMap(), sut.of(world, unsworn))
  }

  @Test
  fun `a master sworn to the Circle holds Temper`() {
    val circle = world.createEntity { id -> add(id, FactionMembership(Faction.CIRCLE)) }

    assertEquals(mapOf(TEMPER to 1), sut.of(world, circle))
  }

  private companion object {
    const val KINDLE = 1500L
    const val TEMPER = 1501L
  }
}
