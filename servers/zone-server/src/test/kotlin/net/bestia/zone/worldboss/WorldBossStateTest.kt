package net.bestia.zone.worldboss

import net.bestia.zone.navigation.route.GroundRoute
import net.bestia.zone.navigation.route.GroundRoute.Point
import net.bestia.zone.worldboss.agenda.BossActivity
import net.bestia.zone.worldboss.persistence.StoredWorldBoss
import org.junit.jupiter.api.Test
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WorldBossStateTest {

  private val lair = Point(0, 0, 12)
  private val awake = WorldBossState.awake(id = 1, bestiaId = 70, lair, now = 0, seconds = 0, nextRaidAt = 900)
  private val way = GroundRoute(listOf(lair, Point(100, 0)))
  private val patrols = awake.setOut(BossActivity.PATROL, way, walkSeconds = 100, staySeconds = 50, now = 1_000)

  @Test
  fun `where it is follows from the time alone`() {
    assertEquals(50, patrols.positionAt(1_050).x)
    assertFalse(patrols.hasArrived(1_099))
    assertEquals(Point(100, 0), patrols.positionAt(5_000))
  }

  @Test
  fun `a fight stops it where it is, and afterwards it takes up its way again`() {
    val fights = patrols.held(share = 0.6, now = 1_050, seconds = 90)

    assertEquals(50, fights.positionAt(3_000).x)

    val goesOn = fights.released(3_050)
    assertEquals(50, goesOn.positionAt(3_050).x)
    assertEquals(3_100, goesOn.arrives)
    assertEquals(0.6, goesOn.healthAt(9_000), "it does not heal on its way")
  }

  @Test
  fun `it heals only while it rests in its lair`() {
    val home = GroundRoute(listOf(Point(100, 0), lair))
    val rests = patrols.hurt(0.5, 1_100).setOut(BossActivity.REST, home, walkSeconds = 100, staySeconds = 90_000, now = 1_100)

    assertEquals(0.5, rests.healthAt(1_200), "still on its way")
    assertEquals(0.75, rests.healthAt(1_200 + WorldBossState.FULL_HEAL_SECONDS / 4), 0.001)
    assertEquals(1.0, rests.healthAt(1_200 + WorldBossState.FULL_HEAL_SECONDS))
  }

  @Test
  fun `a stored boss reads back the same`() {
    val raid = WorldBossState.Raid(settlement = 4, buildings = listOf(11, -12, 13))
    val states = listOf(
      patrols.copy(raid = raid).held(0.4, 1_010, 90),
      patrols.defeated(by = 9, Instant.parse("2026-12-22T10:00:00Z")),
    )

    states.forEach { state ->
      val stored = WorldBossState.of(StoredWorldBoss().also(state::writeTo))

      assertEquals(state.copy(route = stored.route), stored)
      assertEquals(state.route.points, stored.route.points)
    }
  }

  @Test
  fun `one lost to no player's hand is away for a while and comes back hurt`() {
    val lost = patrols.lost(now = 2_000, seconds = 500)

    assertFalse(lost.isAbout)
    assertEquals(lair, lost.positionAt(2_500))
    assertTrue(lost.healthAt(2_500) < 0.2)
  }
}
