package net.bestia.zone.cluster.link

/**
 * One start of one node.
 *
 * @property incarnation counts the starts of [nodeId]. State from a lower one belongs to a process that is gone.
 */
data class LinkPeer(val nodeId: Int, val incarnation: Long)
