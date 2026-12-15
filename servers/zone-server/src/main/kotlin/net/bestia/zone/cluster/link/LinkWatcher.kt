package net.bestia.zone.cluster.link

/** Told when this node can no longer send to a peer on one stream. Runs on a link thread. */
interface LinkWatcher {

  fun peerLost(nodeId: Int, stream: LinkStream)
}
