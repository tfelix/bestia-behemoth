package net.bestia.zone.cluster.link

import io.github.oshai.kotlinlogging.KotlinLogging
import io.netty.bootstrap.Bootstrap
import io.netty.bootstrap.ServerBootstrap
import io.netty.buffer.Unpooled
import io.netty.channel.Channel
import io.netty.channel.ChannelHandler
import io.netty.channel.ChannelInitializer
import io.netty.channel.ChannelOption
import io.netty.channel.WriteBufferWaterMark
import io.netty.channel.nio.NioEventLoopGroup
import io.netty.channel.socket.SocketChannel
import io.netty.channel.socket.nio.NioServerSocketChannel
import io.netty.channel.socket.nio.NioSocketChannel
import io.netty.handler.codec.LengthFieldBasedFrameDecoder
import io.netty.handler.codec.LengthFieldPrepender
import io.netty.handler.flush.FlushConsolidationHandler
import io.netty.util.concurrent.DefaultThreadFactory
import net.bestia.zone.cluster.ClusterConfig
import net.bestia.zone.cluster.ClusterNodeStore.RunningNode
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.context.SmartLifecycle
import org.springframework.stereotype.Component
import java.net.InetSocketAddress
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * The link over TCP. This node opens one connection per peer and stream to send on, and accepts the same from
 * every peer. So no two nodes must agree on who dials, and a full stream holds up no other.
 */
@Component
@ConditionalOnProperty("zone.cluster.link.enabled", havingValue = "true")
class NettyNodeLink(
  private val self: LinkSelf,
  private val dispatch: LinkDispatch,
  private val traffic: LinkTraffic,
  cluster: ClusterConfig,
) : NodeLink, SmartLifecycle {

  private val config = cluster.link
  private val proof = LinkProof(config.secret)
  private val channels = LinkChannels()

  private val acceptGroup = NioEventLoopGroup(1, DefaultThreadFactory("zone-link-accept", true))
  private val ioGroup = NioEventLoopGroup(IO_THREADS, DefaultThreadFactory("zone-link", true))

  @Volatile
  private var server: Channel? = null

  /** Lanes that have a connection or are getting one, so no lane is dialed twice. */
  private val dialed = ConcurrentHashMap.newKeySet<Int>()
  private val probed = ConcurrentHashMap.newKeySet<Int>()

  /** Where the link really listens; differs from the configured port when that is 0. */
  val port: Int
    get() {
      return (server?.localAddress() as? InetSocketAddress)?.port ?: error("The link is not started")
    }

  init {
    traffic.watchPeers { channels.reachable().size }
  }

  override fun start() {
    val bootstrap = ServerBootstrap()
      .group(acceptGroup, ioGroup)
      .channel(NioServerSocketChannel::class.java)
      .childOption(ChannelOption.TCP_NODELAY, true)
      .childOption(ChannelOption.SO_KEEPALIVE, true)
      .childOption(ChannelOption.WRITE_BUFFER_WATER_MARK, waterMark())
      .childHandler(framed { LinkAcceptor(self, proof, channels, dispatch, traffic) })

    server = bootstrap.bind(config.bindAddress, config.port).sync().channel()
    LOG.info { "Node link listens on ${server?.localAddress()}" }
  }

  override fun stop() {
    val listening = server ?: return
    server = null

    listening.close().sync()
    channels.closeAll()
    acceptGroup.shutdownGracefully(0, STOP_SECONDS, TimeUnit.SECONDS).sync()
    ioGroup.shutdownGracefully(0, STOP_SECONDS, TimeUnit.SECONDS).sync()
  }

  override fun isRunning(): Boolean {
    return server != null
  }

  /** Right after the node id is claimed, which the hello needs, and before anything that sends. */
  override fun getPhase(): Int {
    return Int.MIN_VALUE + 1
  }

  /**
   * Brings the connections in line with the nodes that run: dials what is missing, drops what stopped, and
   * measures the way to every peer.
   */
  fun meet(running: List<RunningNode>) {
    val peers = running.filter { it.nodeId != self.nodeId && it.linkEndpoint != null }

    for (peer in peers) {
      channels.know(LinkPeer(peer.nodeId, peer.incarnation))
      LinkStream.entries.forEach { stream -> dialOnce(peer, stream) }
    }

    val runningIds = peers.mapTo(HashSet()) { it.nodeId }
    channels.reachable().filter { it.nodeId !in runningIds }.forEach { channels.closeOutbound(it.nodeId) }

    channels.reachable().forEach { probe(it.nodeId) }
  }

  private fun dialOnce(peer: RunningNode, stream: LinkStream) {
    val lane = laneOf(peer.nodeId, stream)
    if (!dialed.add(lane)) return

    val address = addressOf(peer)
    if (address == null) {
      dialed.remove(lane)
      return
    }

    val target = LinkPeer(peer.nodeId, peer.incarnation)
    Bootstrap()
      .group(ioGroup)
      .channel(NioSocketChannel::class.java)
      .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, config.connectTimeout.toMillis().toInt())
      .option(ChannelOption.TCP_NODELAY, true)
      .option(ChannelOption.SO_KEEPALIVE, true)
      .option(ChannelOption.WRITE_BUFFER_WATER_MARK, waterMark())
      .handler(framed { LinkDialer(target, stream, self, proof, channels, dispatch, traffic) })
      .connect(address)
      .addListener { attempt ->
        if (!attempt.isSuccess) {
          // A crashed node stays listed until it starts again, so this is the usual case for it.
          LOG.debug { "No link to node ${peer.nodeId} at ${peer.linkEndpoint}: ${attempt.cause()?.message}" }
          dialed.remove(lane)
        }
      }
      .channel().closeFuture().addListener { dialed.remove(lane) }
  }

  private fun addressOf(peer: RunningNode): InetSocketAddress? {
    val endpoint = peer.linkEndpoint.orEmpty()
    val port = endpoint.substringAfterLast(':', "").toIntOrNull()
    if (port == null) {
      LOG.warn { "Node ${peer.nodeId} registered the link address '$endpoint', which is no host:port" }
      return null
    }

    return InetSocketAddress(endpoint.substringBeforeLast(':'), port)
  }

  private fun probe(nodeId: Int) {
    if (channels.outbound(nodeId, LinkTopic.ECHO.stream) == null || !probed.add(nodeId)) return

    val asked = System.nanoTime()
    call(nodeId, LinkTopic.ECHO, NOTHING).whenComplete { _, failure ->
      probed.remove(nodeId)
      if (failure == null) {
        traffic.roundTrip(nodeId, System.nanoTime() - asked)
      } else {
        // A peer whose host vanished closes nothing, so silence is the only sign.
        LOG.warn { "Node $nodeId does not answer on the link: ${failure.message}" }
        channels.closeOutbound(nodeId)
      }
    }
  }

  override fun send(to: Int, topic: LinkTopic, payload: ByteArray): Boolean {
    return write(to, topic.stream, LinkFrame.Message(topic, payload))
  }

  override fun call(to: Int, topic: LinkTopic, payload: ByteArray): CompletableFuture<ByteArray> {
    val call = dispatch.openCall(to, topic)

    if (!write(to, topic.stream, LinkFrame.Request(call.id, topic, payload))) {
      dispatch.fail(call, "Node $to is not connected")
    }
    return call.answer
  }

  override fun connectedPeers(): Set<LinkPeer> {
    return channels.reachable()
  }

  private fun write(to: Int, stream: LinkStream, frame: LinkFrame): Boolean {
    if (to == self.nodeId) {
      toSelf(frame)
      return true
    }

    val channel = channels.outbound(to, stream)
    if (channel == null) {
      traffic.refused(LinkTraffic.Refusal.NOT_CONNECTED)
      return false
    }
    if (!channel.isWritable) {
      // Closed, not skipped: a stream with a hole in it is worse than one that starts anew.
      LOG.warn { "Node $to does not keep up on $stream; closing that connection" }
      traffic.refused(LinkTraffic.Refusal.BACKLOG)
      channel.close()
      return false
    }

    val bytes = LinkFrameCodec.encode(frame)
    traffic.sent(to, stream, bytes.size)
    channel.writeAndFlush(Unpooled.wrappedBuffer(bytes), channel.voidPromise())
    return true
  }

  private fun toSelf(frame: LinkFrame) {
    val me = self.peer()
    dispatch.received(me, frame) { answer -> dispatch.received(me, answer) {} }
  }

  private fun framed(handler: () -> ChannelHandler): ChannelInitializer<SocketChannel> {
    return object : ChannelInitializer<SocketChannel>() {
      override fun initChannel(channel: SocketChannel) {
        channel.pipeline().addLast(
          FlushConsolidationHandler(FLUSHES_MERGED, true),
          LengthFieldBasedFrameDecoder(config.maxFrameBytes, 0, LENGTH_BYTES, 0, LENGTH_BYTES),
          LengthFieldPrepender(LENGTH_BYTES),
          handler(),
        )
      }
    }
  }

  private fun waterMark(): WriteBufferWaterMark {
    return WriteBufferWaterMark(config.maxQueuedBytes / 2, config.maxQueuedBytes)
  }

  private fun laneOf(nodeId: Int, stream: LinkStream): Int {
    return nodeId * LinkStream.entries.size + stream.ordinal
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }
    private val NOTHING = ByteArray(0)

    const val IO_THREADS = 2
    const val LENGTH_BYTES = 4
    const val FLUSHES_MERGED = 256
    const val STOP_SECONDS = 2L
  }
}
