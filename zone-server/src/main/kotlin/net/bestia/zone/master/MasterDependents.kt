package net.bestia.zone.master

/**
 * Rows another slice keeps per master, deleted with the master. A port, because the slices that keep such rows sit
 * above `master` and may not be named from here.
 */
fun interface MasterDependents {
  fun deleteFor(masterId: Long)
}
