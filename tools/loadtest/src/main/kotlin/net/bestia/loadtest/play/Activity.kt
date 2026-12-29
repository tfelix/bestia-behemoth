package net.bestia.loadtest.play

/** What one kind of player does over and over. */
interface Activity {

  /** Does one round and returns; the caller pauses and calls again. Blocks its own virtual thread only. */
  fun act()
}
