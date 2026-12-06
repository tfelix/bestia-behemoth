package net.bestia.zone.pantheon

import net.bestia.worldgen.core.HistoryEvent
import net.bestia.zone.world.time.BestiaDateTime

/**
 * One week of feasting in one town.
 *
 * @param startDay the absolute Bestia day the week begins on
 * @param event what a [FeastKind.TOWN_DAY] remembers; null for the patron's feast
 * @param mourning whether the town keeps the week for a disaster it lived through
 */
data class Feast(
  val kind: FeastKind,
  val settlement: Int,
  val startDay: Long,
  val event: HistoryEvent?,
  val mourning: Boolean,
) {

  /** The first absolute day after the feast. */
  val endDay: Long
    get() {
      return startDay + BestiaDateTime.DAYS_PER_WEEK
    }
}
