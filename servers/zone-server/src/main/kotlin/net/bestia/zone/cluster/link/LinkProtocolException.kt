package net.bestia.zone.cluster.link

/** A peer sent bytes this node cannot read. The connection it came on is closed. */
class LinkProtocolException(message: String) : RuntimeException(message)
