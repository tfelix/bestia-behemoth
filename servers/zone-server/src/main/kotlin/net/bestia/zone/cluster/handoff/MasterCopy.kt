package net.bestia.zone.cluster.handoff

/**
 * The master as it is when its session leaves without it, for the node the session goes to. That node judges
 * what the player does by its master from the first moment, before the first image of the ghost feed is there.
 *
 * @property ownerNodeId the node that simulates the master
 * @property image an encoded `GhostImage`
 */
class MasterCopy(val ownerNodeId: Int, val image: ByteArray)
