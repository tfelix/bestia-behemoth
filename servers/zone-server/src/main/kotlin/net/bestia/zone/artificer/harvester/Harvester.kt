package net.bestia.zone.artificer.harvester

import java.time.Instant

/**
 * One Mana Harvester's state: the mana dust loaded, the crystal growing and the crystals waiting in its tray.
 *
 * A crystal in the making already took its seed out of [seedAmount], so [jobSeedItemId] is that seed, and taking
 * the dust back out leaves the crystal growing. Time is wall-clock: a harvester grows whether anybody is near or
 * logged in, and catches up after a restart from [jobDueAt].
 */
data class Harvester(
  val structureId: Long,
  /** The owner's Mana Harvester level, read whenever they load or empty it. */
  val rank: Int = 1,
  /** The loaded dust, one kind at a time; 0 when empty. */
  val seedItemId: Long = 0L,
  val seedAmount: Int = 0,
  /** Waiting crystals, by item id, in the order they first came out. */
  val tray: Map<Long, Int> = emptyMap(),
  /** The seed of the crystal growing now, or 0 when none is. */
  val jobSeedItemId: Long = 0L,
  val jobStartedAt: Instant? = null,
  val jobDueAt: Instant? = null,
) {

  val trayAmount: Int get() = tray.values.sum()

  val isGrowing: Boolean get() = jobSeedItemId != 0L && jobDueAt != null

  fun withCrystal(itemId: Long, amount: Int): Harvester {
    val next = LinkedHashMap(tray)
    next.merge(itemId, amount, Int::plus)
    return copy(tray = next)
  }

  /** No job, and the seed it used is spent. */
  fun idle(): Harvester = copy(jobSeedItemId = 0L, jobStartedAt = null, jobDueAt = null)
}
