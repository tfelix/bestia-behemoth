package net.bestia.zone.pantheon

import io.mockk.every
import io.mockk.mockk
import net.bestia.worldgen.civ.SettlementTier
import net.bestia.worldgen.core.Actor
import net.bestia.worldgen.core.ActorType
import net.bestia.worldgen.core.Chronicle
import net.bestia.worldgen.core.DeityRecord
import net.bestia.worldgen.core.Domain
import net.bestia.worldgen.core.EventKind
import net.bestia.worldgen.core.HistoryEvent
import net.bestia.worldgen.vector.Vec2d
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.settlement.SettlementSite
import net.bestia.zone.world.settlement.SettlementSiteIndex
import net.bestia.zone.world.time.BestiaDateTime
import net.bestia.zone.world.time.Season
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FeastCalendarTest {

  private val chronicle = mockk<Chronicle> {
    every { deities } returns listOf(DeityRecord(0, Domain.SEA, nameSeed = 77L, year = 0, cause = -1))
    every { eventsOf(any()) } answers {
      val town = firstArg<Actor>().index
      listOf(
        event(town * 10 + 1, EventKind.SETTLEMENT_FOUNDED, importance = 60),
        event(town * 10 + 2, EventKind.FLOOD, importance = 35),
      )
    }
  }
  private val worldService = mockk<WorldService> {
    every { config.heightMetres } returns HEIGHT
    every { record.seed } returns 1234L
    every { generated.world.chronicle } returns chronicle
  }
  private val patrons = mockk<TownPatrons> {
    every { of(any()) } answers { TownPatron(firstArg(), 0, Domain.SEA, null) }
  }
  private val sites = mockk<SettlementSiteIndex> {
    every { siteOf(NORTH) } returns site(NORTH, y = HEIGHT * 0.8)
    every { siteOf(NORTH_TOO) } returns site(NORTH_TOO, y = HEIGHT * 0.7)
    every { siteOf(SOUTH) } returns site(SOUTH, y = HEIGHT * 0.2)
  }
  private val calendar = FeastCalendar(patrons, worldService, sites)

  @Test
  fun `a town keeps two separate feast weeks a year, each a whole week`() {
    val feasts = daysOfYear().mapNotNull { calendar.feastOn(NORTH, it) }

    assertEquals(2 * BestiaDateTime.DAYS_PER_WEEK, feasts.size)
    assertEquals(setOf(FeastKind.PATRON, FeastKind.TOWN_DAY), feasts.map { it.kind }.toSet())
    feasts.groupBy { it.kind }.values.forEach { week -> assertEquals(1, week.map { it.startDay }.distinct().size) }
  }

  @Test
  fun `the god's feast falls in its domain's season, shared by its towns in one hemisphere`() {
    val north = patronDays(NORTH)

    assertEquals(north, patronDays(NORTH_TOO))
    north.forEach { assertEquals(Season.SUMMER, seasonOf(it)) }
  }

  @Test
  fun `a southern town keeps the god's feast half a year from a northern one`() {
    val south = patronDays(SOUTH)

    assertNotEquals(patronDays(NORTH), south)
    south.forEach { assertEquals(Season.WINTER, seasonOf(it)) }
  }

  @Test
  fun `the town's own week remembers its greatest memory`() {
    val town = daysOfYear().firstNotNullOf { day -> calendar.feastOn(NORTH, day)?.takeIf { it.kind == FeastKind.TOWN_DAY } }

    assertEquals(EventKind.SETTLEMENT_FOUNDED, town.event?.kind)
    assertTrue(!town.mourning)
  }

  private fun patronDays(settlement: Int): List<Int> {
    return daysOfYear().filter { calendar.feastOn(settlement, it)?.kind == FeastKind.PATRON }.map { it.toInt() }
  }

  private fun seasonOf(dayOfYear: Int): Season {
    return Season.ofMonth(dayOfYear / BestiaDateTime.DAYS_PER_MONTH + 1)
  }

  private fun daysOfYear(): List<Long> {
    return (0L until BestiaDateTime.DAYS_PER_YEAR.toLong()).toList()
  }

  private fun site(index: Int, y: Double): SettlementSite {
    return SettlementSite(index, Vec2d(1000.0, y), SettlementTier.TOWN, null, emptyList())
  }

  private fun event(id: Int, kind: EventKind, importance: Int): HistoryEvent {
    return HistoryEvent(id, 100, kind, listOf(Actor(ActorType.SETTLEMENT, id / 10)), null, emptyList(), importance, "")
  }

  private companion object {
    const val HEIGHT = 100_000.0
    const val NORTH = 1
    const val NORTH_TOO = 2
    const val SOUTH = 3
  }
}
