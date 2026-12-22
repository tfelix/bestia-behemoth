package net.bestia.zone.worldboss

import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.worldboss.WorldBossFixture.Companion.HOUR
import net.bestia.zone.worldboss.WorldBossFixture.Companion.LAIR
import net.bestia.zone.worldboss.WorldBossFixture.Companion.SPECIES
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WorldBossDefeatsTest {

  private val fixture = WorldBossFixture().also { it.planner.runAt(0) }
  private val fates = mockk<WorldBossFates>(relaxed = true)
  private val sut = WorldBossDefeats(fixture.bosses, fates, fixture.news, fixture.clock)
  private val world = testWorld()

  @Test
  fun `a boss players killed is gone for good, and only counts once`() {
    repeat(2) { sut.byPlayers(world, LAIR, account = 9, by = 5) }

    assertFalse(fixture.state().isAbout)
    assertEquals(9, fixture.rows.getValue(LAIR).defeatedBy)
    verify(exactly = 1) { fates.defeated(world, SPECIES, 5, false) }
  }

  @Test
  fun `the town it was raiding hears that it is saved`() {
    fixture.bosses.change(LAIR) { it.copy(raid = WorldBossState.Raid(settlement = 4, buildings = listOf(11))) }

    sut.byPlayers(world, LAIR, account = 9, by = 5)

    verify { fixture.news.drivenOff(4) }
    assertNull(fixture.state().raid)
  }

  @Test
  fun `a boss that died of something else comes back later`() {
    sut.byNobody(LAIR)
    assertFalse(fixture.state().isAbout)

    fixture.liveUntil(4.0)
    assertFalse(fixture.state().isAbout)

    fixture.liveUntil(5.0)
    assertTrue(fixture.state().isAbout)
    assertTrue(fixture.state().healthAt(5 * HOUR) < 0.2)
    verify(exactly = 0) { fates.defeated(any(), any(), any(), any()) }
  }
}
