package net.bestia.zone.cluster.link

import io.github.oshai.kotlinlogging.KotlinLogging
import io.netty.buffer.ByteBuf
import io.netty.buffer.ByteBufUtil
import io.netty.buffer.Unpooled
import io.netty.channel.ChannelHandlerContext
import io.netty.channel.SimpleChannelInboundHandler

/**
 * One connection this node opened to [target] for one [stream]. It is used for sending only after the other
 * side welcomed it; afterwards only answers to calls come back on it.
 */
class LinkDialer(
  private val target: LinkPeer,
  private val stream: LinkStream,
  private val self: LinkSelf,
  private val proof: LinkProof,
  private val channels: LinkChannels,
  private val dispatch: LinkDispatch,
  private val traffic: LinkTraffic,
) : SimpleChannelInboundHandler<ByteBuf>() {

  private var welcomedBy: LinkPeer? = null

  override fun channelRead0(ctx: ChannelHandlerContext, frame: ByteBuf) {
    val bytes = ByteBufUtil.getBytes(frame)
    val peer = welcomedBy

    if (peer == null) {
      shakeHands(ctx, LinkHandshakeCodec.decode(bytes))
    } else {
      takeAnswer(peer, bytes)
    }
  }

  private fun shakeHands(ctx: ChannelHandlerContext, step: LinkHandshake) {
    when (step) {
      is LinkHandshake.Challenge -> answer(ctx, step)
      is LinkHandshake.Welcome -> welcomed(ctx, step)
      is LinkHandshake.Refused -> {
        LOG.warn { "Node ${target.nodeId} refused the link: ${step.reason}" }
        ctx.close()
      }

      is LinkHandshake.Hello -> throw LinkProtocolException("The node that was dialed sent a hello")
    }
  }

  private fun answer(ctx: ChannelHandlerContext, challenge: LinkHandshake.Challenge) {
    if (challenge.version != LinkHandshake.VERSION) {
      LOG.warn {
        "Node ${target.nodeId} speaks link version ${challenge.version}, this node ${LinkHandshake.VERSION}. " +
          "All nodes of a cluster must run the same build."
      }
      ctx.close()
      return
    }

    val me = self.peer()
    val hello = LinkHandshake.Hello(me, target.nodeId, stream, proof.of(challenge.nonce, me, target.nodeId, stream))
    ctx.writeAndFlush(Unpooled.wrappedBuffer(LinkHandshakeCodec.encode(hello)))
  }

  private fun welcomed(ctx: ChannelHandlerContext, welcome: LinkHandshake.Welcome) {
    val peer = LinkPeer(target.nodeId, welcome.incarnation)
    if (!channels.know(peer)) {
      LOG.warn { "The address of node ${target.nodeId} is still served by its older start ${welcome.incarnation}" }
      ctx.close()
      return
    }

    welcomedBy = peer
    channels.addOutbound(peer, stream, ctx.channel())
    LOG.info { "Link to node ${peer.nodeId} (start ${peer.incarnation}) is up for $stream" }
  }

  private fun takeAnswer(peer: LinkPeer, bytes: ByteArray) {
    traffic.received(peer.nodeId, stream, bytes.size)

    val frame = LinkFrameCodec.decode(bytes) as? LinkFrame.Response
      ?: throw LinkProtocolException("Only answers may come back on a connection this node opened")
    dispatch.received(peer, frame) {}
  }

  override fun channelInactive(ctx: ChannelHandlerContext) {
    if (welcomedBy != null) {
      LOG.info { "Link to node ${target.nodeId} is down for $stream" }
      dispatch.peerLost(target.nodeId, stream)
    }
    super.channelInactive(ctx)
  }

  @Deprecated("Deprecated in Java")
  override fun exceptionCaught(ctx: ChannelHandlerContext, cause: Throwable) {
    LOG.warn { "Closing the link connection to node ${target.nodeId}: ${cause.message}" }
    ctx.close()
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
