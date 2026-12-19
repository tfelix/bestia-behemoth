package net.bestia.zone.worldevent.creature

/** Every event creature a node simulates, told once a second. Parallel arrays, one entry per creature. */
class CreatureCensusNews(
  val ids: LongArray,
  val events: Array<String>,
  val subjectIds: LongArray,
  val x: LongArray,
  val y: LongArray,
  val z: LongArray,
)
