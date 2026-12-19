package net.bestia.zone.cluster.move

/**
 * Picks the move group a node gives away to shed a share of its load. The entities in a group stand for its
 * load. A group next to the other node's ground is preferred, so each node keeps one block and the border,
 * where ghosts cost, stays short.
 */
object GroupChoice {

  /**
   * @param entitiesByGroup the entities of each group this node owns whole
   * @param touchesTarget whether a group borders ground of the node that takes it
   * @param share the share of all entities to give away, at most
   * @return null when every group would move more than twice [share]: then nothing moves
   */
  fun pick(entitiesByGroup: Map<Int, Int>, touchesTarget: (Int) -> Boolean, share: Double): Int? {
    if (entitiesByGroup.size < 2) return null
    val all = entitiesByGroup.values.sum().coerceAtLeast(1)
    val shares = entitiesByGroup.mapValues { (_, entities) -> entities.toDouble() / all }
    val pool = shares.filterKeys(touchesTarget).ifEmpty { shares }

    val fitting = pool.filterValues { it <= share }.maxWithOrNull(compareBy({ it.value }, { -it.key }))
    if (fitting != null && fitting.value > 0.0) return fitting.key

    // Nothing small enough holds anything: the smallest group that holds something, unless it overshoots much.
    return pool.filterValues { it > 0.0 && it <= 2 * share }.minWithOrNull(compareBy({ it.value }, { it.key }))?.key
  }
}
