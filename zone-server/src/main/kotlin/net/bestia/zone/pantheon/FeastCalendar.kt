package net.bestia.zone.pantheon

import net.bestia.worldgen.climate.Seasons
import net.bestia.worldgen.core.Actor
import net.bestia.worldgen.core.ActorType
import net.bestia.worldgen.core.EventKind
import net.bestia.worldgen.core.GenRng
import net.bestia.worldgen.core.HistoryEvent
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.settlement.SettlementSiteIndex
import net.bestia.zone.world.time.BestiaDateTime
import org.springframework.stereotype.Service
import java.util.concurrent.ConcurrentHashMap

/**
 * When each town feasts: one Bestia week for its god, in the god's season as the town's hemisphere has it, and one
 * for the greatest thing its history remembers. Worked out from the chronicle, never stored.
 */
@Service
class FeastCalendar(
  private val patrons: TownPatrons,
  private val worldService: WorldService,
  private val sites: SettlementSiteIndex,
) : FeastDays {

  /** Weeks of the year, `0 until WEEKS_PER_YEAR`, or null when the town keeps no such feast. */
  private class Weeks(val patron: Int?, val town: Int?, val event: HistoryEvent?)

  private val weeks = ConcurrentHashMap<Int, Weeks>()

  /** The feast [settlement] keeps on absolute Bestia [day], or null on an ordinary day. */
  fun feastOn(settlement: Int, day: Long): Feast? {
    val town = weeksOf(settlement)
    val week = BestiaDateTime.weekOfYearOn(day)
    val start = day - BestiaDateTime.dayOfWeekOn(day)

    return when (week) {
      town.patron -> Feast(FeastKind.PATRON, settlement, start, null, mourning = false)
      town.town -> Feast(FeastKind.TOWN_DAY, settlement, start, town.event, mourning = town.event?.kind in MOURNED)
      else -> null
    }
  }

  override fun isPatronFeast(settlement: Int, day: Long): Boolean {
    return feastOn(settlement, day)?.kind == FeastKind.PATRON
  }

  /** The day of the week [settlement]'s god keeps, `0 until DAYS_PER_WEEK`, or null for a town with no god. */
  fun godsDayOf(settlement: Int): Int? {
    val patron = patrons.of(settlement) ?: return null
    val deity = worldService.generated.world.chronicle.deities.getOrNull(patron.deity) ?: return null

    return Math.floorMod(GenRng.hash(deity.nameSeed, WEEKDAY_SALT), BestiaDateTime.DAYS_PER_WEEK)
  }

  fun isGodsDay(settlement: Int, day: Long): Boolean {
    return godsDayOf(settlement) == BestiaDateTime.dayOfWeekOn(day)
  }

  /** What [settlement]'s own week remembers, or null for a town with no history of its own. */
  fun remembranceOf(settlement: Int): HistoryEvent? {
    return weeksOf(settlement).event
  }

  private fun weeksOf(settlement: Int): Weeks {
    return weeks.computeIfAbsent(settlement, ::resolve)
  }

  private fun resolve(settlement: Int): Weeks {
    val site = sites.siteOf(settlement) ?: return Weeks(null, null, null)
    val patron = patronWeekOf(settlement, site.centre.y / worldService.config.heightMetres)
    val event = remembered(settlement) ?: return Weeks(patron, null, null)

    var town = Math.floorMod(GenRng.hash(worldService.record.seed, event.id.toLong(), TOWN_SALT), WEEKS)
    if (town == patron) town = (town + 1) % WEEKS

    return Weeks(patron, town, event)
  }

  /** The god's season is the local one, so a southern town feasts half a year from its northern sister. */
  private fun patronWeekOf(settlement: Int, northwards: Double): Int? {
    val patron = patrons.of(settlement) ?: return null
    val deity = worldService.generated.world.chronicle.deities.getOrNull(patron.deity) ?: return null
    val local = DomainCustoms.of(patron.domain).feastSeason
    val season = if (Seasons.hemisphereSign(northwards) >= 0.0) local else local.opposite
    val week = Math.floorMod(GenRng.hash(deity.nameSeed, PATRON_SALT), BestiaDateTime.WEEKS_PER_MONTH)

    return season.northernQuarter * BestiaDateTime.WEEKS_PER_MONTH + week
  }

  /** The most important of the town's own memories; the earliest wins a tie. */
  private fun remembered(settlement: Int): HistoryEvent? {
    return worldService.generated.world.chronicle.eventsOf(Actor(ActorType.SETTLEMENT, settlement))
      .filter { it.kind in REMEMBERED }
      .sortedWith(compareByDescending<HistoryEvent> { it.importance }.thenBy { it.id })
      .firstOrNull()
  }

  private companion object {
    const val WEEKS = BestiaDateTime.WEEKS_PER_YEAR
    const val PATRON_SALT = 0xFEA57L
    const val TOWN_SALT = 0x70DA1L
    const val WEEKDAY_SALT = 0x6DA7L

    /** What a town marks with a week of mourning. */
    val MOURNED = setOf(
      EventKind.SIEGE, EventKind.SETTLEMENT_SACKED, EventKind.FLOOD, EventKind.PLAGUE, EventKind.FAMINE,
      EventKind.ERUPTION, EventKind.BLIGHT_SPREAD,
    )

    val REMEMBERED = MOURNED + setOf(EventKind.SETTLEMENT_FOUNDED, EventKind.WARD_RAISED, EventKind.MONUMENT_BUILT)
  }
}
