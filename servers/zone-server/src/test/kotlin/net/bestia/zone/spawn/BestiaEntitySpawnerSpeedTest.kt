package net.bestia.zone.spawn

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.ai.ecs.AiAgentFactory
import net.bestia.zone.ai.profile.AiProfileRegistry
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.battle.status.CombatValuesPool
import net.bestia.zone.bestia.BestiaCatalogue
import net.bestia.zone.bestia.persistence.Bestia
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.movement.ecs.Speed
import net.bestia.zone.navigation.profile.MovementProfileRegistry
import kotlin.test.Test
import kotlin.test.assertEquals

class BestiaEntitySpawnerSpeedTest {

  private val catalogue = mockk<BestiaCatalogue> {
    every { learnsetUpTo(any(), any()) } returns emptyList()
    every { byId(SNAIL) } returns species(SNAIL, "snail", moveSpeed = 2f)
    every { byId(STRIDER) } returns species(STRIDER, "strider", moveSpeed = 6f)
  }

  private val sut = BestiaEntitySpawner(
    bestiaCatalogue = catalogue,
    aiProfileRegistry = mockk<AiProfileRegistry>(relaxed = true),
    aiAgentFactory = mockk<AiAgentFactory>(relaxed = true),
    movementProfileRegistry = MovementProfileRegistry().apply { load() },
    statusEffectService = mockk<StatusEffectService>(relaxed = true),
    combatValuesPool = CombatValuesPool()
  )

  private val world = testWorld()

  @Test
  fun `a slow species spawns slow`() {
    assertSpawnsWith(SNAIL, 2f)
  }

  @Test
  fun `a fast species spawns fast`() {
    assertSpawnsWith(STRIDER, 6f)
  }

  /** The base speed too: every recalc starts from it, so a buff that ends would else leave the wrong one. */
  private fun assertSpawnsWith(speciesId: Long, expected: Float) {
    val speed = world.getOrThrow(sut.spawnMob(world, bestiaId = speciesId, pos = Vec3L(0, 0, 0)), Speed::class)

    assertEquals(expected, speed.speed)
    assertEquals(expected, speed.baseSpeed)
  }

  private fun species(id: Long, identifier: String, moveSpeed: Float): Bestia {
    return Bestia(
      id = id, identifier = identifier, levelMin = 3, levelMax = 3, experienceReward = 5, health = 10, mana = 8,
      moveSpeed = moveSpeed
    )
  }

  private companion object {
    const val SNAIL = 1L
    const val STRIDER = 2L
  }
}
