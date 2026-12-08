package net.bestia.zone.cluster

/** Two zone processes with one node id would hand out the same entity ids and both write the same rows. */
class NodeIdInUseException(nodeId: Int) : IllegalStateException(
  "Another zone node with zone.shard-id $nodeId is alive. Every node needs its own id."
)
