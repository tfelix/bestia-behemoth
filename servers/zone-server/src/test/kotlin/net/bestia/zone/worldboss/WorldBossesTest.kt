package net.bestia.zone.worldboss

import net.bestia.zone.worldboss.WorldBossFixture.Companion.LAIR
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WorldBossesTest {

  private val fixture = WorldBossFixture()
  private val bosses = fixture.bosses

  init {
    fixture.planner.runAt(0)
  }

  @Test
  fun `what the database says does not undo a change that is not stored yet`() {
    fixture.holdsJobs = true
    bosses.change(LAIR) { it.hurt(0.5, now = 10) }

    bosses.refresh()
    assertEquals(0.5, fixture.state().health)

    fixture.waitingJobs.removeFirst()()
    bosses.refresh()
    assertEquals(0.5, fixture.state().health)
    assertEquals(0.5, fixture.rows.getValue(LAIR).health)
  }

  @Test
  fun `a change that is stored while the database is read is not undone`() {
    fixture.holdsJobs = true
    bosses.change(LAIR) { it.hurt(0.5, now = 10) }
    fixture.afterRead = { fixture.waitingJobs.removeFirst()() }

    bosses.refresh()

    assertEquals(0.5, fixture.state().health)
  }

  @Test
  fun `a change of another node is seen, and one made here is added to it`() {
    fixture.rows.getValue(LAIR).nextRaidSecond = 77
    bosses.change(LAIR) { it.hurt(0.5, now = 10) }
    bosses.refresh()

    assertEquals(77, fixture.state().nextRaidAt)
    assertEquals(0.5, fixture.state().health)
  }

  @Test
  fun `the bosses of an earlier world are forgotten`() {
    fixture.worldId = 8

    bosses.forgetOtherWorlds()
    bosses.refresh()

    assertTrue(fixture.rows.isEmpty())
    assertNull(bosses.of(LAIR))
  }
}
