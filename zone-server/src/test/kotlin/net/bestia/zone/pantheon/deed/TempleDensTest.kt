package net.bestia.zone.pantheon.deed

import io.mockk.every
import io.mockk.mockk
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import net.bestia.worldgen.vector.Vec2d
import net.bestia.zone.bestia.persistence.Bestia
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.pantheon.TempleTowns
import net.bestia.zone.questgen.QuestgenConfig
import net.bestia.zone.spawn.ecs.DenIdentity
import net.bestia.zone.spawn.ecs.WildSpawnerService
import net.bestia.zone.world.WorldService
import net.bestia.zone.worldevent.alpha.AlphaDens

class TempleDensTest {

  private val alphaDens = mockk<AlphaDens> {
    every { all } returns listOf(den(NEAR_HALE, 1_000.0), den(BETWEEN, 2_900.0), den(FAR_OUT, 9_000.0))
  }
  private val temples = mockk<TempleTowns> {
    every { centres } returns mapOf(HALE to Vec2d(0.0, 0.0), DUNMERE to Vec2d(4_000.0, 0.0))
  }
  private val worldService = mockk<WorldService> { every { config.voxelSize } returns 2.0 }

  private val dens = TempleDens(alphaDens, temples, worldService, QuestgenConfig())

  @Test
  fun `a den troubles the nearest temple town within reach`() {
    assertEquals(HALE, dens.townOf(NEAR_HALE))
    assertEquals(DUNMERE, dens.townOf(BETWEEN))
    assertNull(dens.townOf(FAR_OUT))
    assertTrue(dens.isTroubling(HALE))
  }

  @Test
  fun `a beast counts only when it dies close to its den`() {
    assertTrue(dens.isAtDen(NEAR_HALE, Vec3L(510, 0, 0)))
    assertFalse(dens.isAtDen(NEAR_HALE, Vec3L(600, 0, 0)))
  }

  private fun den(featureId: Long, x: Double): AlphaDens.AlphaDen {
    val den = WildSpawnerService.Den(DenIdentity(featureId, 1, 1), WOLF, Vec3L((x / 2).toLong(), 0, 0), pack = 3, range = 10, activationRange = 60)

    return AlphaDens.AlphaDen(den, mockk<Bestia>(), Vec2d(x, 0.0), prowl = Vec2d(x, 10.0))
  }

  private companion object {
    const val HALE = 1
    const val DUNMERE = 2
    const val NEAR_HALE = 10L
    const val BETWEEN = 11L
    const val FAR_OUT = 12L
    const val WOLF = 5L
  }
}
