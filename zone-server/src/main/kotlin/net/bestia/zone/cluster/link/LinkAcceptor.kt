package net.bestia.zone.cluster.link

import io.github.oshai.kotlinlogging.KotlinLogging
import io.netty.buffer.ByteBuf
import io.netty.buffer.ByteBufUtil
import io.netty.buffer.Unpooled
import io.netty.channel.ChannelFutureListener
import io.netty.channel.ChannelHandlerContext
import io.netty.channel.SimpleChannelInboundHandler
import java.security.SecureRandom

/**
 * One connection another node opened to this one. Nothing it sends is looked at before its hello proved that
 * it is a node of this cluster and means this node.
 */
class LinkAcceptor(
  private val self: LinkSelf,
  private val proof: LinkProof,
  private val channels: LinkChannels,
  private val dispatch: LinkDispatch,
  private val traffic: LinkTraffic,
) : SimpleChannelInboundHandler<ByteBuf>() {

  private val nonce = ByteArray(NONCE_BYTES).also { RANDOM.nextBytes(it) }
  private var accepted: LinkHandshake.Hello? = null

  override fun channelActive(ctx: ChannelHandlerContext) {
    write(ctx, LinkHandshakeCodec.encode(LinkHandshake.Challenge(LinkHandshake.VERSION, nonce)))
    super.channelActive(ctx)
  }

  override fun channelRead0(ctx: ChannelHandlerContext, frame: ByteBuf) {
    val bytes = ByteBufUtil.getBytes(frame)
    val hello = accepted

    if (hello == null) {
      greet(ctx, bytes)
    } else {
      take(ctx, hello, bytes)
    }
  }

  private fun greet(ctx: ChannelHandlerContext, bytes: ByteArray) {
    val hello = LinkHandshakeCodec.decode(bytes) as? LinkHandshake.Hello
      ?: throw LinkProtocolException("The first frame of a link connection must be a hello")

    val refusal = refusalOf(hello)
    if (refusal != null) {
      LOG.warn { "Refused a link connection from ${ctx.channel().remoteAddress()}: $refusal" }
      ctx.writeAndFlush(Unpooled.wrappedBuffer(LinkHandshakeCodec.encode(LinkHandshake.Refused(refusal))))
        .addListener(ChannelFutureListener.CLOSE)
      return
    }

    accepted = hello
    channels.addInbound(hello.from, ctx.channel())
    write(ctx, LinkHandshakeCodec.encode(LinkHandshake.Welcome(self.peer().incarnation)))
  }

  private fun refusalOf(hello: LinkHandshake.Hello): String? {
    // The proof first: a stranger learns nothing about this node from the other answers.
    if (!proof.holds(hello, nonce)) return "the hello does not prove the cluster secret"
    if (hello.to != self.nodeId) return "the hello is for node ${hello.to}, this is node ${self.nodeId}"
    if (hello.from.nodeId == self.nodeId) return "the hello claims this node's own id"
    if (!channels.know(hello.from)) return "a newer start of node ${hello.from.nodeId} is known"

    return null
  }

  private fun take(ctx: ChannelHandlerContext, hello: LinkHandshake.Hello, bytes: ByteArray) {
    traffic.received(hello.from.nodeId, hello.stream, bytes.size)

    val frame = LinkFrameCodec.decode(bytes)
    if (frame is LinkFrame.Response) throw LinkProtocolException("An answer arrived on a connection that asked nothing")

    dispatch.received(hello.from, frame) { answer ->
      val encoded = LinkFrameCodec.encode(answer)
      traffic.sent(hello.from.nodeId, hello.stream, encoded.size)
      write(ctx, encoded)
    }
  }

  private fun write(ctx: ChannelHandlerContext, bytes: ByteArray) {
    if (!ctx.channel().isWritable) {
      traffic.refused(LinkTraffic.Refusal.BACKLOG)
      ctx.close()
      return
    }
    ctx.writeAndFlush(Unpooled.wrappedBuffer(bytes))
  }

  @Deprecated("Deprecated in Java")
  override fun exceptionCaught(ctx: ChannelHandlerContext, cause: Throwable) {
    LOG.warn { "Closing the link connection from ${ctx.channel().remoteAddress()}: ${cause.message}" }
    ctx.close()
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }
    private val RANDOM = SecureRandom()

    const val NONCE_BYTES = 16
  }
}
