package net.bestia.zone.worldevent.creature

/**
 * What a node tells the others once a second: every event creature it simulates, and what it asks of creatures
 * it does not simulate itself. Parallel arrays, one entry per creature.
 *
 * @property doomed creatures to destroy, wherever they are
 * @property homeIds creatures to send to [homeX], [homeY], [homeZ]
 */
class CreatureCensusNews(
  val ids: LongArray,
  val events: Array<String>,
  val subjectIds: LongArray,
  val x: LongArray,
  val y: LongArray,
  val z: LongArray,
  val doomed: LongArray,
  val homeIds: LongArray,
  val homeX: LongArray,
  val homeY: LongArray,
  val homeZ: LongArray,
)
