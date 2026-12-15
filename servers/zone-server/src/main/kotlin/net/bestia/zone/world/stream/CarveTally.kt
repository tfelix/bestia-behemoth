package net.bestia.zone.world.stream

/**
 * Keeps count of what carves take out of the ground, saved and restored with the terrain it counts. Owned here so
 * the terrain can feed a higher slice without depending on it. Tick thread only.
 */
interface CarveTally {

  /** Every carve, whoever made it and whether anybody was paid for it. */
  fun record(result: ChunkService.CarveResult)

  fun restoreAll()

  fun flushDirty(): Int
}
