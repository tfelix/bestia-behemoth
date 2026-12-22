package net.bestia.zone.worldboss.agenda

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.navigation.route.GroundRoute.Point
import net.bestia.zone.worldboss.WorldBossFixture
import net.bestia.zone.worldboss.WorldBossFixture.Companion.DAY
import net.bestia.zone.worldboss.WorldBossFixture.Companion.HOUR
import net.bestia.zone.worldboss.WorldBossFixture.Companion.HUNTING_GROUND
import net.bestia.zone.worldboss.WorldBossFixture.Companion.LAIR
import net.bestia.zone.worldboss.WorldBossFixture.Companion.PATROL_SPOT
import net.bestia.zone.worldboss.WorldBossState
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import java.time.Instant

/** The days of a boss nobody is near: there is no world here, so nothing of this can need a body. */
class BossPlannerTest {

  private val fixture = WorldBossFixture()

  private fun state(): WorldBossState {
    return fixture.state()
  }

  @Test
  fun `no boss is planned before the boot has read the species`() {
    fixture.planner.run()
    assertTrue(fixture.bosses.states().isEmpty())

    fixture.boot.onReady()
    fixture.planner.run()
    assertEquals(1, fixture.bosses.states().size)
  }

  private fun position(): Point {
    return state().positionAt(fixture.now)
  }

  @Test
  fun `it goes through its day by the clock`() {
    fixture.liveUntil(5.0)
    assertEquals(BossActivity.REST, state().activity)
    assertEquals(state().lair, position())

    fixture.liveUntil(11.0)
    assertEquals(BossActivity.PATROL, state().activity)
    assertEquals(PATROL_SPOT, position())

    fixture.liveUntil(15.5)
    assertEquals(BossActivity.HUNT, state().activity)
    assertEquals(HUNTING_GROUND, position())

    fixture.liveUntil(19.0)
    assertEquals(BossActivity.FEED, state().activity)
    assertEquals(HUNTING_GROUND, position(), "it eats where it hunted")

    fixture.liveUntil(23.0)
    assertEquals(BossActivity.REST, state().activity)
    assertEquals(state().lair, position())
  }

  @Test
  fun `each step is stored, so a restart goes on where it was`() {
    fixture.liveUntil(11.0)
    val before = state()

    fixture.bosses.handleWorldRecreated(mockk())
    fixture.bosses.refresh()

    assertEquals(before.activity, state().activity)
    assertEquals(before.positionAt(fixture.now), position())
  }

  @Test
  fun `a badly hurt boss goes home whatever the hour and stays until its wounds have closed`() {
    fixture.liveUntil(11.0)
    fixture.bosses.change(LAIR) { it.hurt(0.2, fixture.now) }

    fixture.liveUntil(13.0)
    assertEquals(BossActivity.RECOVER, state().activity)

    fixture.liveUntil(24.0)
    assertEquals(BossActivity.RECOVER, state().activity)
    assertEquals(state().lair, position())

    fixture.liveUntil(31.0)
    assertNotEquals(BossActivity.RECOVER, state().activity)
    assertTrue(state().healthAt(fixture.now) >= 0.89, "it left with ${state().healthAt(fixture.now)}")
  }

  @Test
  fun `a fight holds its agenda until nobody renews it`() {
    fixture.liveUntil(11.0)
    val at = position()
    fixture.bosses.change(LAIR) { it.held(0.8, fixture.now, seconds = 2 * HOUR) }

    fixture.liveUntil(12.9)
    assertEquals(BossActivity.PATROL, state().activity)
    assertEquals(at, position())

    fixture.liveUntil(14.0)
    assertNull(state().heldSince)
    assertEquals(BossActivity.HUNT, state().activity)
  }

  @Test
  fun `it marches on a town, wrecks what its routine says and goes home`() {
    every { fixture.raids.firstTarget(any()) } returns BossRaids.Target(TOWN, building = 11, Point(3_000, 0))
    every { fixture.raids.nextTarget(any(), any()) } returns BossRaids.Target(TOWN, building = 12, Point(3_020, 0))
    val buildings = LinkedHashSet<List<Long>>()
    val activities = LinkedHashSet<BossActivity>()

    while (fixture.now < 6 * DAY) {
      fixture.step()
      val raid = state().raid ?: continue
      buildings += raid.buildings
      activities += state().activity
    }

    assertEquals(setOf(listOf(11L), listOf(11L, 12L)), buildings)
    assertEquals(setOf(BossActivity.RAID), activities)
    assertNull(state().raid)
    verify(exactly = 1) { fixture.news.marchesOn(TOWN) }
    verify(exactly = 1) { fixture.news.raided(TOWN) }
    verify(exactly = 0) { fixture.news.drivenOff(any()) }
  }

  @Test
  fun `a boss hurt badly on a raid gives it up`() {
    raids()
    fixture.bosses.change(LAIR) { it.hurt(0.3, fixture.now) }

    fixture.liveUntil(fixture.now / HOUR + 2.0)

    assertNull(state().raid)
    assertEquals(BossActivity.RECOVER, state().activity)
    assertTrue(state().nextRaidAt > fixture.now + 2 * DAY)
    verify(exactly = 1) { fixture.news.drivenOff(TOWN) }
    verify(exactly = 0) { fixture.news.raided(any()) }
  }

  @Test
  fun `a boss led away from a town goes home and does not turn back to it`() {
    raids()
    fixture.bosses.change(LAIR) { it.returning(fixture.now) }

    fixture.liveUntil(fixture.now / HOUR + 1.0)

    assertNull(state().raid)
    verify(exactly = 1) { fixture.news.drivenOff(TOWN) }
  }

  @Test
  fun `a boss without a town in reach keeps to its days`() {
    fixture.liveUntil(5 * 24.0 + 11)

    assertEquals(BossActivity.PATROL, state().activity)
    assertTrue(state().nextRaidAt > fixture.now)
  }

  @Test
  fun `without a way to anywhere it stays, and it always finds home`() {
    fixture.liveUntil(11.0)
    every { fixture.territory.way(any(), any(), any()) } returns null

    fixture.liveUntil(19.0)
    assertEquals(PATROL_SPOT, position())

    fixture.liveUntil(23.0)
    assertEquals(state().lair, position())
  }

  @Test
  fun `a defeated boss does nothing any more`() {
    fixture.liveUntil(11.0)
    fixture.bosses.change(LAIR) { it.defeated(by = 9, Instant.EPOCH) }
    val dead = state()

    fixture.liveUntil(40.0)

    assertEquals(dead, state())
  }

  /** Lives until it stands before the first house of [TOWN]. */
  private fun raids() {
    every { fixture.raids.firstTarget(any()) } returns BossRaids.Target(TOWN, building = 11, Point(3_000, 0))
    do fixture.step() while (state().raid == null || !state().hasArrived(fixture.now))
  }

  private companion object {
    const val TOWN = 4
  }
}
