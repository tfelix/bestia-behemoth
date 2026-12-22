package net.bestia.zone.wanderer

import net.bestia.zone.navigation.route.GroundRoute
import io.mockk.every
import io.mockk.verify
import net.bestia.zone.wanderer.persistence.StoredCompany.Phase
import net.bestia.zone.wanderer.persistence.StoredDate
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WandererPlannerTest {

  private val fixture = WandererFixture()

  @Test
  fun `a company enters the world in a town of its first stop`() {
    fixture.runAt(0)

    assertEquals(Phase.STAYING, fixture.state().phase)
    assertTrue(fixture.state().settlement in setOf(1, 2))
    assertEquals(10 * HOUR, fixture.state().untilSecond)
  }

  @Test
  fun `after its stay it walks to the next stop, is on the road in between and leaves a memory behind`() {
    fixture.standIn(fixture.townA, until = 1_000)

    fixture.runAt(999)
    assertEquals(Phase.STAYING, fixture.state().phase)

    fixture.runAt(1_000)
    val travelling = fixture.state()
    assertEquals(Phase.TRAVELLING, travelling.phase)
    assertEquals(3, travelling.settlement)
    // 5 000 tiles at 2 tiles a real second, on a calendar three times as fast.
    assertEquals(1_000L + 7_500, travelling.untilSecond)
    assertEquals(GroundRoute.Point(2_500, 0), travelling.positionAt(1_000L + 3_750))
    verify { fixture.news.wasHere(fixture.company, 1) }

    fixture.runAt(8_500)
    assertEquals(Phase.STAYING, fixture.state().phase)
    assertEquals(8_500 + 4 * HOUR, fixture.state().untilSecond)
  }

  @Test
  fun `an open stop is announced for the hour it arrives`() {
    fixture.standIn(fixture.village, stopIndex = 1, until = 0)

    fixture.runAt(0)

    verify { fixture.news.coming(fixture.company, any(), fixture.state().untilSecond) }
  }

  @Test
  fun `it does not go back to where it just was`() {
    fixture.standIn(fixture.townA, until = 0)
    fixture.runAt(0)
    fixture.runAt(7_500)
    fixture.runAt(7_500 + 4 * HOUR)

    assertEquals(fixture.townB.index, fixture.state().settlement)
  }

  @Test
  fun `a town that falls while the company is under way is given up and the notice taken back`() {
    fixture.standIn(fixture.village, stopIndex = 1, until = 0)
    fixture.runAt(0)
    val target = fixture.state().settlement!!

    fixture.fallen += target
    fixture.runAt(600)

    assertNotEquals(target, fixture.state().settlement)
    verify { fixture.news.notComing(fixture.company, target) }
  }

  @Test
  fun `a town it cannot walk to is skipped`() {
    every { fixture.roads.between(any(), fixture.village.at) } returns null
    fixture.standIn(fixture.townA, until = 0)

    fixture.runAt(0)

    assertEquals(fixture.townB.index, fixture.state().settlement)
  }

  @Test
  fun `with no way anywhere it stays another while`() {
    every { fixture.roads.between(any(), any()) } returns null
    fixture.standIn(fixture.townA, until = 0)

    fixture.runAt(0)

    assertEquals(Phase.STAYING, fixture.state().phase)
    assertTrue(fixture.state().untilSecond > 0)
  }

  @Test
  fun `a date makes it leave early, stay to the end and then forget the date`() {
    fixture.standIn(fixture.townA)
    val date = fixture.dates.save(StoredDate("band", 2, 0, startsAtSecond = 60_000, endsAtSecond = 80_000))

    fixture.runAt(1_000)
    assertEquals(Phase.STAYING, fixture.state().phase, "it is far too early to leave")

    fixture.runAt(40_000)
    assertEquals(Phase.TRAVELLING, fixture.state().phase)
    assertEquals(date.id, fixture.state().dateId)

    fixture.runAt(55_000)
    assertEquals(2, fixture.state().settlement)
    assertEquals(80_000, fixture.state().untilSecond)

    fixture.runAt(80_000)
    assertEquals(Phase.TRAVELLING, fixture.state().phase)
    assertTrue(fixture.dateRows.isEmpty())
  }

  @Test
  fun `a date is announced once, and only in the last days before it`() {
    fixture.standIn(fixture.townA, until = Long.MAX_VALUE)
    fixture.dates.save(StoredDate("band", 2, 0, startsAtSecond = 20 * DAY, endsAtSecond = 21 * DAY))

    fixture.runAt(DAY)
    verify(exactly = 0) { fixture.news.coming(any(), any(), any()) }

    fixture.runAt(15 * DAY)
    fixture.runAt(15 * DAY + 60)
    verify(exactly = 1) { fixture.news.coming(fixture.company, fixture.townB, 20 * DAY) }
  }

  @Test
  fun `a date it is already in town for only makes it stay`() {
    fixture.standIn(fixture.townB, until = 5_000)
    fixture.dates.save(StoredDate("band", 2, 0, startsAtSecond = 6_000, endsAtSecond = 30_000))

    fixture.runAt(4_000)

    assertEquals(Phase.STAYING, fixture.state().phase)
    assertEquals(30_000, fixture.state().untilSecond)
  }

  @Test
  fun `a company that broke up is left alone`() {
    fixture.standIn(fixture.townA, until = 0)
    fixture.companies.change("band") {
      it.phase = Phase.BROKEN_UP
      true
    }

    fixture.runAt(1_000_000)

    assertEquals(Phase.BROKEN_UP, fixture.state().phase)
    assertNull(fixture.state().dateId)
  }

  private companion object {
    const val HOUR = 3_600L
    const val DAY = 24 * HOUR
  }
}
