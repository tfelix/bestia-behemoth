package net.bestia.zone.cluster.move

/**
 * Decides when ground should move from the busiest node to the idlest. It waits until the same two nodes stood
 * out for [BalancerConfig.rounds] looks, and rests after every move: a move costs the players on that ground a
 * moment, and moving back and forth would cost it again and again.
 */
class BalanceRule(private val config: BalancerConfig, private val nanoTime: () -> Long = System::nanoTime) {

  /** @property share how much of its load the giving node should give away, 0 to 0.5 */
  data class Move(val from: Int, val to: Int, val share: Double)

  private var standingOut: Pair<Int, Int>? = null
  private var looks = 0
  private var restUntilNanos: Long? = null

  /** One look at the loads of all nodes. @return a move when it is time for one */
  fun look(loads: Collection<NodeLoad>): Move? {
    val candidate = candidateIn(loads)
    val pair = candidate?.let { it.from to it.to }
    looks = if (pair != null && pair == standingOut) looks + 1 else if (pair != null) 1 else 0
    standingOut = pair

    val resting = restUntilNanos?.let { nanoTime() - it < 0 } == true
    if (candidate == null || looks < config.rounds || resting) return null

    looks = 0
    standingOut = null
    restUntilNanos = nanoTime() + config.rest.toNanos()

    return candidate
  }

  private fun candidateIn(loads: Collection<NodeLoad>): Move? {
    val busiest = loads.filter { it.cells > 0 }.maxByOrNull { it.tickShare } ?: return null
    val idlest = loads
      .filter { it.takesCells && it.nodeId != busiest.nodeId && it.heapShare < config.fullHeap }
      .minByOrNull { it.tickShare } ?: return null
    val gap = busiest.tickShare - idlest.tickShare
    if (busiest.tickShare <= config.startAbove || gap < config.gap) return null

    return Move(busiest.nodeId, idlest.nodeId, share = gap / (2 * busiest.tickShare))
  }
}
