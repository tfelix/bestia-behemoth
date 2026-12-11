package net.bestia.zone.cluster.link

import java.util.concurrent.CompletableFuture

/**
 * A link without a network. A frame is encoded, handed over and decoded on the sender's thread, so a test sees
 * the effect as soon as `send` returns.
 */
class InMemoryNodeLink(
  private val hub: InMemoryLinkHub,
  private val self: LinkSelf,
  private val dispatch: LinkDispatch,
  private val traffic: LinkTraffic,
) : NodeLink {

  init {
    LinkWire.warmUp()
    hub.join(self.nodeId, this)
  }

  fun leave() {
    hub.leave(self.nodeId, this)
  }

  /** Another node left the hub, which is this link's lost connection. */
  fun lost(nodeId: Int) {
    LinkStream.entries.forEach { stream -> dispatch.peerLost(nodeId, stream) }
  }

  override fun send(to: Int, topic: LinkTopic, payload: ByteArray): Boolean {
    return deliver(to, topic.stream, LinkFrame.Message(topic, payload))
  }

  override fun call(to: Int, topic: LinkTopic, payload: ByteArray): CompletableFuture<ByteArray> {
    val call = dispatch.openCall(to, topic)

    if (!deliver(to, topic.stream, LinkFrame.Request(call.id, topic, payload))) {
      dispatch.fail(call, "Node $to is not connected")
    }
    return call.answer
  }

  override fun connectedPeers(): Set<LinkPeer> {
    return hub.all().filter { it !== this }.mapTo(HashSet()) { it.self.peer() }
  }

  private fun deliver(to: Int, stream: LinkStream, frame: LinkFrame): Boolean {
    val target = hub.find(to)
    if (target == null) {
      traffic.refused(LinkTraffic.Refusal.NOT_CONNECTED)
      return false
    }

    val bytes = LinkWire.encode(frame)
    traffic.sent(to, stream, bytes.size)
    target.accept(self.peer(), stream, bytes)
    return true
  }

  private fun accept(from: LinkPeer, stream: LinkStream, bytes: ByteArray) {
    traffic.received(from.nodeId, stream, bytes.size)
    dispatch.received(from, LinkWire.frameOf(bytes)) { answer -> deliver(from.nodeId, stream, answer) }
  }
}
