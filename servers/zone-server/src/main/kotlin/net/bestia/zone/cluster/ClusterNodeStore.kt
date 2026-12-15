package net.bestia.zone.cluster

/** The rows that say which zone nodes exist. A port, so the claim rules are tested without a database. */
interface ClusterNodeStore {

  fun find(nodeId: Int): NodeRow?

  /** @return false when a row for [nodeId] was there already */
  fun insert(nodeId: Int, endpoints: NodeCard): Boolean

  /**
   * Starts the next incarnation of [seen]'s node.
   *
   * @return false when the row is no longer as [seen] was read: somebody else beat or took it meanwhile
   */
  fun takeOver(seen: NodeRow, endpoints: NodeCard): Boolean

  /** @return false when [incarnation] no longer owns the row */
  fun beat(nodeId: Int, incarnation: Long): Boolean

  fun markStopped(nodeId: Int, incarnation: Long)

  /** Every node that did not stop in order. A crashed node is among them until it starts again. */
  fun running(): List<RunningNode>

  /**
   * @property beat counts heartbeats. A starting node compares two readings of it instead of two clocks.
   * @property stopped the node shut down in order, so its id is free at once
   */
  data class NodeRow(val nodeId: Int, val incarnation: Long, val beat: Long, val stopped: Boolean)

  data class RunningNode(
    val nodeId: Int,
    val incarnation: Long,
    val linkEndpoint: String?,
    val simulatesWorld: Boolean = true,
    val publicEndpoint: String = "",
  )
}
