package net.bestia.bus

/**
 * Picks the zone node to ask for an account that is in no directory: one that is not in the world, or nobody
 * at all. Any node can answer from the database, so the choice only has to find one that is up.
 */
class NodeChoice(
  private val board: NodeBoard,
  private val defaultNode: String,
  private val nowMillis: () -> Long = System::currentTimeMillis,
) {

  @Volatile
  private var live: List<String> = emptyList()

  @Volatile
  private var readAtMillis = Long.MIN_VALUE

  /**
   * The node [accountId] last played on while it is up: its things in the world are most likely there. Then the
   * configured node, then any node that is up. The configured node also when the board cannot be read.
   */
  fun nodeFor(accountId: Long): String {
    val up = liveNodes()
    if (up.isEmpty()) return defaultNode

    val home = if (accountId > 0) runCatching { board.homeOf(accountId) }.getOrNull() else null

    return when {
      home != null && home in up -> home
      defaultNode in up -> defaultNode
      else -> up.first()
    }
  }

  /** A node that is up and is not [nodeId], for a second try after [nodeId] did not listen. */
  fun another(nodeId: String): String? {
    return liveNodes().firstOrNull { it != nodeId }
  }

  private fun liveNodes(): List<String> {
    val now = nowMillis()
    if (now - readAtMillis in 0 until CACHE_MILLIS) return live

    // Sorted, so every api-server picks the same node while the board does not change.
    live = runCatching { board.notices().filter { it.simulatesWorld }.map { it.nodeId }.sorted() }.getOrDefault(emptyList())
    readAtMillis = now

    return live
  }

  private companion object {
    const val CACHE_MILLIS = 5_000L
  }
}
