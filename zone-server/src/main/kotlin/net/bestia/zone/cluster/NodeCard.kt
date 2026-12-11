package net.bestia.zone.cluster

/**
 * What a node says about itself when it registers. The addresses are `host:port`.
 *
 * @property public the game socket, for clients
 * @property link the node link, for other nodes; null when this node runs alone
 * @property simulatesWorld false for a node that owns no ground
 */
data class NodeCard(val public: String, val link: String?, val simulatesWorld: Boolean = true)
