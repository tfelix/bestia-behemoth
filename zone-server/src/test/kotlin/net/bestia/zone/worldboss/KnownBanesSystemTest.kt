package net.bestia.zone.worldboss

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.battle.damage.KnownBanes
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.fact.ecs.KnownFacts
import net.bestia.zone.identity.ecs.Master
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class KnownBanesSystemTest {

  private val monsters = mockk<WorldBossMonsters> { every { all() } returns mapOf(WYRM_SPECIES to WYRM, 71L to 3) }
  private val system = KnownBanesSystem(monsters)
  private val world = testWorld()

  @Test
  fun `a master who learned a boss's bane carries it into battle`() {
    val facts = KnownFacts()
    val master = world.createEntity { id ->
      add(id, Master(9))
      add(id, facts)
    }
    system.update(world, 5f)
    assertNull(world.get(master, KnownBanes::class), "nothing learned, nothing carried")

    facts.add(BossBanes.baneOf(WYRM))
    system.update(world, 5f)

    assertEquals(setOf(WYRM_SPECIES), world.get(master, KnownBanes::class)?.species)
  }

  private companion object {
    const val WYRM = 2
    const val WYRM_SPECIES = 70L
  }
}
