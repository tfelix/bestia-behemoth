package net.bestia.zone.pantheon

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.worldgen.core.Domain
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.honor.HonorAct
import net.bestia.zone.honor.HonorService
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.settlement.SettlementSiteIndex
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.world.time.BestiaDateTime
import net.bestia.zone.worldevent.contract.ContributionLedger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FeastContestSystemTest {

  private var today = 0L

  private val ledger = ContributionLedger()
  private val clock = mockk<BestiaClock> { every { now() } answers { dayOf(today) } }
  private val patrons = mockk<TownPatrons> {
    every { of(TOWN) } returns TownPatron(TOWN, 0, Domain.HUNT, null)
    every { godNameOf(any()) } returns "Orvath"
  }
  private val prizes = mockk<FeastPrizes>(relaxed = true)
  private val honor = mockk<HonorService>(relaxed = true) {
    every { localAmountOf(HonorAct.WIN_FEAST_CONTEST) } returns LOCAL_HONOR
  }
  private val sites = mockk<SettlementSiteIndex> { every { siteOf(any()) } returns null }
  private val worldService = mockk<WorldService>(relaxed = true)
  private val system = FeastContestSystem(ledger, clock, patrons, prizes, honor, sites, worldService, mockk(relaxed = true))
  private val world = testWorld()
  private val key = TempleOfferings.contestKey(TOWN, FEAST_START)

  @Test
  fun `the contest stays open while the feast lasts`() {
    offer(1, "Pilgrim 1", 10.0)
    today = FEAST_START + BestiaDateTime.DAYS_PER_WEEK - 1

    system.update(world, 0f)

    assertEquals(1, ledger.sharesOf(key).size)
    verify(exactly = 0) { prizes.send(any(), any(), any()) }
  }

  @Test
  fun `after the feast the three most generous are sent the god's laurel and honoured by the town, away or not`() {
    val present = (1L..3L).map { master(it) }
    (1L..3L).forEach { offer(it, "Pilgrim $it", 10.0 * it) }
    offer(AWAY, "Wanderer", 100.0)
    today = FEAST_START + BestiaDateTime.DAYS_PER_WEEK

    system.update(world, 0f)

    listOf(AWAY, 3L, 2L).forEach { winner ->
      verify(exactly = 1) { prizes.send(winner, BlessingTheme.VALOR, any()) }
      verify(exactly = 1) { honor.changeSettlement(winner, any(), TOWN, LOCAL_HONOR) }
    }
    verify(exactly = 0) { prizes.send(1L, any(), any()) }
    verify(exactly = 1) { honor.rewardGlobal(any(), HonorAct.WIN_FEAST_CONTEST, present[2]) }
    verify(exactly = 0) { honor.rewardGlobal(any(), any(), present[0]) }
    assertTrue(ledger.sharesOf(key).isEmpty())
  }

  /** Noon of absolute Bestia [day]. */
  private fun dayOf(day: Long): BestiaDateTime {
    val bestiaSeconds = day * BestiaDateTime.HOURS_PER_DAY * 3_600 + 12 * 3_600

    return BestiaDateTime.since(java.time.Duration.ofSeconds((bestiaSeconds / BestiaDateTime.SPEED_FACTOR).toLong()))
  }

  private fun offer(masterId: Long, name: String, points: Double) {
    ledger.add(key, masterId, name, TempleOfferings.AXIS, points)
  }

  private fun master(masterId: Long): EntityId {
    return world.createEntity { id ->
      add(id, Master(masterId = masterId, name = "Pilgrim $masterId"))
    }
  }

  private companion object {
    const val TOWN = 3
    const val FEAST_START = 600L
    const val AWAY = 99L
    const val LOCAL_HONOR = 15
  }
}
