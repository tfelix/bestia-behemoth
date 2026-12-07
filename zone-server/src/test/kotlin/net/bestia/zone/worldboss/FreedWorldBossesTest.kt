package net.bestia.zone.worldboss

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.ecs.EntityVisual
import net.bestia.zone.entity.ecs.VisualKind
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.spawn.ecs.DenIdentity
import net.bestia.zone.spawn.ecs.DenMember
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FreedWorldBossesTest {

  private val monsters = mockk<WorldBossMonsters> {
    every { monsterOf(any()) } returns null
    every { monsterOf(WYRM_SPECIES) } returns 2
  }
  private val freed = FreedWorldBosses(monsters)
  private val world = testWorld()

  private fun boss(species: Long = WYRM_SPECIES) = world.createEntity { id ->
    add(id, EntityVisual(VisualKind.BESTIA, species))
    add(id, Position(10, 20, 3))
  }

  @Test
  fun `a world boss nobody owns and no den holds walks free`() {
    val wyrm = boss()

    assertTrue(freed.isFreed(world, wyrm))
    assertEquals(listOf(FreedWorldBosses.Standing(-3, WYRM_SPECIES, net.bestia.zone.geometry.Vec3L(10, 20, 3))), freed.standing(world))
  }

  @Test
  fun `a boss in its lair, a caught one and a plain beast are not freed bosses`() {
    val inLair = boss().also { world.add(it, DenMember(DenIdentity(5, 1, 1))) }
    val caught = boss().also { world.add(it, Account(8)) }
    val wolf = boss(species = 3)

    assertFalse(freed.isFreed(world, inLair))
    assertFalse(freed.isFreed(world, caught))
    assertFalse(freed.isFreed(world, wolf))
  }

  private companion object {
    const val WYRM_SPECIES = 70L
  }
}
