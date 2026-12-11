package net.bestia.bus

/**
 * What a zone node says about itself to whoever sends clients to it.
 *
 * @property publicEndpoint `host:port` of the node's game socket
 * @property simulatesWorld false for a node that only passes connections on
 * @property players how many accounts play on the node
 */
data class NodeNotice(val nodeId: String, val publicEndpoint: String, val simulatesWorld: Boolean, val players: Int)
