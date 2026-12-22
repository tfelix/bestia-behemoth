package net.bestia.zone.worldboss.agenda

import kotlin.random.Random

/**
 * What a species of world boss does with its day, as `world-boss-routines.yml` says.
 *
 * @property species the identifier of the bestia
 * @property alongShore it patrols the coast instead of open country
 */
data class BossRoutine(
  val species: String,
  val territoryMetres: Double,
  val day: List<Entry>,
  val raids: Raids,
  val alongShore: Boolean = false,
) {

  /** @property from the Bestia hour it begins; it lasts until the next entry's */
  data class Entry(val from: Int, val does: BossActivity)

  /** Every how many Bestia days it marches on a town, and how many buildings it wrecks there. */
  data class Raids(val minDays: Int, val maxDays: Int, val buildings: Int) {

    /** The Bestia second of the next one, for a boss that is done with the last at [now]. */
    fun nextAfter(now: Long, random: Random): Long {
      return now + random.nextLong(minDays * SECONDS_PER_DAY, maxDays * SECONDS_PER_DAY + 1)
    }
  }

  fun activityAt(hour: Int): BossActivity {
    // Before the first entry of the day, the last one of the day before still holds.
    return (day.lastOrNull { it.from <= hour } ?: day.last()).does
  }

  private companion object {
    const val SECONDS_PER_DAY = 24 * 3_600L
  }
}
