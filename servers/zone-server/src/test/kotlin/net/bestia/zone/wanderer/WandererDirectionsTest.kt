package net.bestia.zone.wanderer

import net.bestia.zone.navigation.route.GroundRoute
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.wanderer.WandererDirections.SetDate
import net.bestia.zone.wanderer.WandererPlanner.Destination
import net.bestia.zone.wanderer.persistence.StoredCompany.Phase
import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class WandererDirectionsTest {

  private val fixture = WandererFixture()
  private val realNow = Instant.parse("2027-01-08T18:00:00Z")
  private val sut = WandererDirections(
    fixture.companies, fixture.planner, fixture.dates, fixture.towns, fixture.news, fixture.clock,
    Clock.fixed(realNow, ZoneOffset.UTC),
  )
  private val jobs = mockk<AsyncJobExecutor> {
    every { submit(any(), any()) } answers { secondArg<() -> Unit>().invoke() }
  }
  private val losses = CompanyLosses(fixture.catalogue, fixture.companies, fixture.dates, fixture.news, jobs)

  @Test
  fun `a real date becomes the Bestia second that far ahead, and reads back as the same moment`() {
    fixture.standIn(fixture.townA)
    fixture.now = 5_000
    val at = realNow.plus(Duration.ofHours(2))

    val date = assertIs<SetDate.Kept>(sut.setDate(fixture.company, fixture.townB, at)).date

    assertEquals(5_000 + 2 * 3_600 * 3L, date.startsAtSecond)
    assertEquals(at, sut.realTimeOf(date.startsAtSecond))
  }

  @Test
  fun `a date that passed or that nobody can walk to in time is refused`() {
    fixture.standIn(fixture.townA)

    assertEquals(SetDate.Passed, sut.setDate(fixture.company, fixture.townB, realNow))
    // 10 000 tiles at 2 a second are 5 000 seconds.
    val tooFar = assertIs<SetDate.TooFar>(sut.setDate(fixture.company, fixture.townB, realNow.plusSeconds(1_000)))
    assertEquals(Duration.ofSeconds(4_000), tooFar.late)
    assertTrue(fixture.dateRows.isEmpty())
  }

  @Test
  fun `a paused company stands still and arrives that much later`() {
    fixture.standIn(fixture.townA)
    fixture.now = 1_000
    sut.send(fixture.company, Destination(fixture.townB.at, 2))
    val arrival = fixture.state().untilSecond

    fixture.now = 4_000
    assertTrue(sut.pause(fixture.company))
    val stoppedAt = fixture.state().positionAt(4_000)
    fixture.runAt(500_000)
    assertEquals(stoppedAt, fixture.state().positionAt(500_000))

    assertTrue(sut.resume(fixture.company))
    assertEquals(stoppedAt, fixture.state().positionAt(500_000))
    assertEquals(arrival + 496_000, fixture.state().untilSecond)
    assertFalse(sut.resume(fixture.company))
  }

  @Test
  fun `a company sent away comes back only when it is placed`() {
    fixture.standIn(fixture.townA, until = 0)
    assertTrue(sut.sendAway(fixture.company))
    fixture.runAt(100_000)
    assertEquals(Phase.AWAY, fixture.state().phase)

    assertTrue(sut.place(fixture.company, Destination(GroundRoute.Point(7, 7), null)))
    assertEquals(GroundRoute.Point(7, 7), fixture.state().positionAt(fixture.now))
    assertTrue(fixture.state().stop.isShow)
  }

  @Test
  fun `the death of a member breaks the company up for good`() {
    fixture.standIn(fixture.townA)
    sut.setDate(fixture.company, fixture.townB, realNow.plus(Duration.ofDays(1)))

    losses.killed("band", "singer", GroundRoute.Point(12, 0))
    losses.killed("band", "drummer", GroundRoute.Point(13, 0))

    assertEquals(Phase.BROKEN_UP, fixture.state().phase)
    assertEquals("singer", fixture.state().lostMember)
    assertTrue(fixture.dateRows.isEmpty())
    verify(exactly = 1) { fixture.news.brokeUp(fixture.company, any(), GroundRoute.Point(12, 0), listOf(1)) }
    assertFalse(sut.place(fixture.company, Destination(GroundRoute.Point(7, 7), null)))
    assertFalse(sut.send(fixture.company, Destination(fixture.townB.at, 2)))
  }
}
