package net.bestia.zone.worldboss

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.navigation.route.GroundRoute.Point
import net.bestia.zone.worldboss.WorldBossFixture.Companion.HOUR
import net.bestia.zone.worldboss.WorldBossFixture.Companion.SPECIES
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FreedWorldBossesTest {

  private val fixture = WorldBossFixture()
  private val monsters = mockk<WorldBossMonsters> {
    every { monsterOf(any()) } returns null
    every { monsterOf(SPECIES) } returns 2
  }
  private val freed = FreedWorldBosses(monsters, fixture.bosses, fixture.routines, fixture.clock, Random(1))

  @Test
  fun `a boss whose seal broke makes its lair there and stands on the board under its own id`() {
    freed.free(SPECIES, Vec3L(10, 20, 3))

    assertEquals(listOf(FreedWorldBosses.Standing(BOARD_ID, SPECIES, Point(10, 20))), freed.standing())
    assertEquals(Point(10, 20), fixture.rows.getValue(BOARD_ID).let { Point(it.lairX, it.lairY, it.lairZ) })
  }

  @Test
  fun `it stays at the broken seal for a while before its days begin`() {
    fixture.now = 8 * HOUR
    freed.free(SPECIES, Vec3L(10, 20, 3))

    fixture.liveUntil(9.4)
    assertEquals(Point(10, 20), freed.standing().single().at)

    fixture.liveUntil(11.0)
    assertEquals(WorldBossFixture.PATROL_SPOT, freed.standing().single().at)
  }

  @Test
  fun `a boss in its lair, a defeated one and a plain beast are not freed bosses`() {
    fixture.planner.runAt(0)
    freed.free(SPECIES, Vec3L(10, 20, 3))
    fixture.bosses.change(BOARD_ID) { it.defeated(by = 8, Instant.EPOCH) }
    freed.free(3, Vec3L(1, 1, 1))

    assertTrue(freed.standing().isEmpty())
    assertNull(freed.boardIdOf(3))
  }

  private companion object {
    const val BOARD_ID = -3L
  }
}
