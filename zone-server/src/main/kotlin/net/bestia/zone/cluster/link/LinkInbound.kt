package net.bestia.zone.cluster.link

import io.github.oshai.kotlinlogging.KotlinLogging
import io.grpc.stub.ServerCallStreamObserver
import io.grpc.stub.StreamObserver
import java.security.SecureRandom

/**
 * One stream another node opened to this one. Nothing it sends is looked at before its hello proved that it is a
 * node of this cluster and means this node.
 */
class LinkInbound(
  private val self: LinkSelf,
  private val proof: LinkProof,
  private val channels: LinkChannels,
  private val dispatch: LinkDispatch,
  private val traffic: LinkTraffic,
  out: ServerCallStreamObserver<ByteArray>,
  maxQueuedBytes: Int,
) : StreamObserver<ByteArray> {

  private val writer = LinkWriter(out)
  private val nonce = ByteArray(NONCE_BYTES).also { RANDOM.nextBytes(it) }

  @Volatile
  private var connection: LinkConnection? = null

  init {
    out.setOnReadyThreshold(maxQueuedBytes)
    writer.writeStep(LinkWire.encode(LinkHandshake.Challenge(LinkHandshake.VERSION, nonce)))
  }

  override fun onNext(bytes: ByteArray) {
    try {
      val accepted = connection
      if (accepted == null) {
        greet(bytes)
      } else {
        take(accepted, bytes)
      }
    } catch (e: LinkProtocolException) {
      LOG.warn { "Closing a link stream from node ${connection?.peer?.nodeId ?: "unknown"}: ${e.message}" }
      connection?.close(e.message.orEmpty()) ?: writer.cancel(e.message.orEmpty())
    }
  }

  private fun greet(bytes: ByteArray) {
    val hello = LinkWire.stepOf(bytes) as? LinkHandshake.Hello
      ?: throw LinkProtocolException("The first message of a link stream must be a hello")

    val refusal = refusalOf(hello)
    if (refusal != null) {
      LOG.warn { "Refused a link stream claiming node ${hello.from.nodeId}: $refusal" }
      writer.writeStep(LinkWire.encode(LinkHandshake.Refused(refusal)))
      writer.complete()
      return
    }

    val accepted = LinkConnection(hello.from, hello.stream, writer)
    connection = accepted
    channels.addInbound(accepted)
    writer.writeStep(LinkWire.encode(LinkHandshake.Welcome(self.peer().incarnation)))
  }

  private fun refusalOf(hello: LinkHandshake.Hello): String? {
    // The proof first: a stranger learns nothing about this node from the other answers.
    if (!proof.holds(hello, nonce)) return "the hello does not prove the cluster secret"
    if (hello.to != self.nodeId) return "the hello is for node ${hello.to}, this is node ${self.nodeId}"
    if (hello.from.nodeId == self.nodeId) return "the hello claims this node's own id"
    if (!channels.know(hello.from)) return "a newer start of node ${hello.from.nodeId} is known"

    return null
  }

  private fun take(accepted: LinkConnection, bytes: ByteArray) {
    val from = accepted.peer
    traffic.received(from.nodeId, accepted.stream, bytes.size)
    val frame = LinkWire.frameOf(bytes)
    if (frame is LinkFrame.Response) throw LinkProtocolException("An answer arrived on a stream that asked nothing")

    dispatch.received(from, frame) { answer ->
      val encoded = LinkWire.encode(answer)
      if (accepted.write(encoded)) {
        traffic.sent(from.nodeId, accepted.stream, encoded.size)
      } else if (accepted.isOpen) {
        traffic.refused(LinkTraffic.Refusal.BACKLOG)
        accepted.close("node ${from.nodeId} does not keep up")
      }
    }
  }

  override fun onError(cause: Throwable) {
    writer.ended()
    connection?.ended()
  }

  override fun onCompleted() {
    writer.complete()
    connection?.ended()
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }
    private val RANDOM = SecureRandom()
    const val NONCE_BYTES = 16
  }
}
