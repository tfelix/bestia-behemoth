package net.bestia.zone.cluster.link

/** What a link message is about. It decides the receiver on the other node and the [stream] it travels on. */
enum class LinkTopic(val wireId: Int, val stream: LinkStream) {
  ECHO(1, LinkStream.CALLS);

  companion object {
    private val byWireId = entries.associateBy { it.wireId }

    fun ofWireId(wireId: Int): LinkTopic? {
      return byWireId[wireId]
    }
  }
}
