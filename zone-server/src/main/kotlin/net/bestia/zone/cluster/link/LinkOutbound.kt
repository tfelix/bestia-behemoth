package net.bestia.zone.cluster.link

import io.github.oshai.kotlinlogging.KotlinLogging
import io.grpc.stub.ClientCallStreamObserver
import io.grpc.stub.ClientResponseObserver

/**
 * One stream this node opened to [target] for one [stream]. It is used for sending only after the other side
 * welcomed it; afterwards only answers to calls come back on it.
 *
 * @param ended called once when the stream is gone, handshake or not
 */
class LinkOutbound(
  private val target: LinkPeer,
  private val stream: LinkStream,
  private val self: LinkSelf,
  private val proof: LinkProof,
  private val channels: LinkChannels,
  private val dispatch: LinkDispatch,
  private val traffic: LinkTraffic,
  private val ended: () -> Unit,
) : ClientResponseObserver<ByteArray, ByteArray> {

  private lateinit var writer: LinkWriter

  @Volatile
  private var connection: LinkConnection? = null

  override fun beforeStart(requests: ClientCallStreamObserver<ByteArray>) {
    writer = LinkWriter(requests)
  }

  override fun onNext(bytes: ByteArray) {
    try {
      val welcomed = connection
      if (welcomed == null) {
        shakeHands(LinkWire.stepOf(bytes))
      } else {
        takeAnswer(welcomed, bytes)
      }
    } catch (e: LinkProtocolException) {
      LOG.warn { "Closing the link stream to node ${target.nodeId}: ${e.message}" }
      connection?.close(e.message.orEmpty()) ?: writer.cancel(e.message.orEmpty())
    }
  }

  private fun shakeHands(step: LinkHandshake) {
    when (step) {
      is LinkHandshake.Challenge -> answer(step)
      is LinkHandshake.Welcome -> welcomed(step)
      is LinkHandshake.Refused -> {
        LOG.warn { "Node ${target.nodeId} refused the link: ${step.reason}" }
        writer.cancel("refused")
      }
      is LinkHandshake.Hello -> throw LinkProtocolException("The node that was dialed sent a hello")
    }
  }

  private fun answer(challenge: LinkHandshake.Challenge) {
    if (challenge.version != LinkHandshake.VERSION) {
      LOG.warn {
        "Node ${target.nodeId} speaks link version ${challenge.version}, this node ${LinkHandshake.VERSION}. " +
          "All nodes of a cluster must run the same build."
      }
      writer.cancel("other link version")
      return
    }

    val me = self.peer()
    val hello = LinkHandshake.Hello(me, target.nodeId, stream, proof.of(challenge.nonce, me, target.nodeId, stream))
    writer.writeStep(LinkWire.encode(hello))
  }

  private fun welcomed(welcome: LinkHandshake.Welcome) {
    val peer = LinkPeer(target.nodeId, welcome.incarnation)
    if (!channels.know(peer)) {
      LOG.warn { "The address of node ${target.nodeId} is still served by its older start ${welcome.incarnation}" }
      writer.cancel("older start")
      return
    }

    val welcomed = LinkConnection(peer, stream, writer)
    connection = welcomed
    channels.addOutbound(welcomed)
    LOG.info { "Link to node ${peer.nodeId} (start ${peer.incarnation}) is up for $stream" }
  }

  private fun takeAnswer(welcomed: LinkConnection, bytes: ByteArray) {
    traffic.received(welcomed.peer.nodeId, stream, bytes.size)
    val frame = LinkWire.frameOf(bytes) as? LinkFrame.Response
      ?: throw LinkProtocolException("Only answers may come back on a stream this node opened")

    dispatch.received(welcomed.peer, frame) {}
  }

  override fun onError(cause: Throwable) {
    gone()
  }

  override fun onCompleted() {
    gone()
  }

  private fun gone() {
    writer.ended()
    val welcomed = connection
    if (welcomed != null) {
      LOG.info { "Link to node ${target.nodeId} is down for $stream" }
      welcomed.ended()
      dispatch.peerLost(target.nodeId, stream)
    }
    ended()
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
