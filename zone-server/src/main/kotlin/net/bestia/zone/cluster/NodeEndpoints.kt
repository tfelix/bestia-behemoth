package net.bestia.zone.cluster

/**
 * Where a node is reached, each as `host:port`.
 *
 * @property public the game socket, for clients
 * @property link the node link, for other nodes; null when this node runs alone
 */
data class NodeEndpoints(val public: String, val link: String?)
