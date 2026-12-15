package net.bestia.zone.cluster.link

/** The lanes between two nodes. Each has its own connection, so a burst on one does not hold up another. */
enum class LinkStream(val wireId: Int) {
  /** Copies of state that a peer shows or reads. */
  REPLICATION(1),

  /** Client messages on the way between a player's gateway node and sim node. */
  RELAY(2),

  /** Handoffs and requests that wait for an answer. */
  CALLS(3);

  companion object {
    fun ofWireId(wireId: Int): LinkStream? {
      return entries.firstOrNull { it.wireId == wireId }
    }
  }
}
