package net.bestia.zone.cluster.link

/** What a link message is about. It decides the receiver on the other node and the [stream] it travels on. */
enum class LinkTopic(val wireId: Int, val stream: LinkStream) {
  ECHO(1, LinkStream.CALLS),

  /** Gateway to sim node: what a client connection did. See `cluster.relay`. */
  CLIENT_CONNECTED(2, LinkStream.RELAY),
  CLIENT_IN(3, LinkStream.RELAY),
  CLIENT_DISCONNECTED(4, LinkStream.RELAY),

  /** Sim node to gateway: what goes to client connections. */
  CLIENT_OUT(5, LinkStream.RELAY),
  CLIENT_CLOSE(6, LinkStream.RELAY);

  companion object {
    private val byWireId = entries.associateBy { it.wireId }

    fun ofWireId(wireId: Int): LinkTopic? {
      return byWireId[wireId]
    }
  }
}
