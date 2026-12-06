package net.bestia.zone.pantheon

import net.bestia.worldgen.core.Domain

/**
 * A town's god as play needs it.
 *
 * @param deity index into the chronicle's deities
 * @param sacredSpecies the one species the town spares, or null when its god holds none sacred near here
 */
data class TownPatron(
  val settlement: Int,
  val deity: Int,
  val domain: Domain,
  val sacredSpecies: Long?
)
