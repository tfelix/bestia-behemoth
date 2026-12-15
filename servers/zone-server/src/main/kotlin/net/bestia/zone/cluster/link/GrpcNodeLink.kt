package net.bestia.zone.cluster.link

import io.github.oshai.kotlinlogging.KotlinLogging
import io.grpc.CallOptions
import io.grpc.ManagedChannel
import io.grpc.Server
import io.grpc.netty.shaded.io.grpc.netty.NettyChannelBuilder
import io.grpc.netty.shaded.io.grpc.netty.NettyServerBuilder
import io.grpc.netty.shaded.io.netty.channel.ChannelOption
import io.grpc.stub.ClientCalls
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
 * The link over gRPC. This node opens one stream per peer and [LinkStream] to send on, each over a connection
 * of its own, and accepts the same from every peer. So no two nodes must agree on who dials, and a full stream
 * holds up no other. gRPC keeps the connections alive and notices a peer whose host vanished.
 */
@Component
@ConditionalOnProperty("zone.cluster.link.enabled", havingValue = "true")
class GrpcNodeLink(
  private val self: LinkSelf,
  private val dispatch: LinkDispatch,
  private val traffic: LinkTraffic,
  cluster: ClusterConfig,
) : NodeLink, SmartLifecycle {

  private val config = cluster.link
  private val proof = LinkProof(config.secret)
  private val channels = LinkChannels()

  @Volatile
  private var server: Server? = null

  /** The gRPC channel of every lane that has a stream or is getting one, so no lane is dialed twice. */
  private val lanes = ConcurrentHashMap<Int, ManagedChannel>()
  private val probed = ConcurrentHashMap.newKeySet<Int>()

  /** Where the link really listens; differs from the configured port when that is 0. */
  val port: Int
    get() {
      return server?.port ?: error("The link is not started")
    }

  init {
    LinkWire.warmUp()
    traffic.watchPeers { channels.reachable().size }
  }

  override fun start() {
    server = NettyServerBuilder.forAddress(InetSocketAddress(config.bindAddress, config.port))
      // Receivers and responders never wait (see `LinkReceiver`), so they run on gRPC's own threads.
      .directExecutor()
      .maxInboundMessageSize(config.maxFrameBytes)
      .permitKeepAliveTime(KEEP_ALIVE_SECONDS / 2, TimeUnit.SECONDS)
      .permitKeepAliveWithoutCalls(true)
      .addService(LinkService.definition { out -> LinkInbound(self, proof, channels, dispatch, traffic, out, config.maxQueuedBytes) })
      .build()
      .start()
    LOG.info { "Node link listens on ${config.bindAddress}:$port" }
  }

  override fun stop() {
    val listening = server ?: return
    server = null
    channels.closeAll("this node stops")
    listening.shutdownNow()
    lanes.values.forEach { it.shutdownNow() }
    listening.awaitTermination(STOP_SECONDS, TimeUnit.SECONDS)
    lanes.values.forEach { it.awaitTermination(STOP_SECONDS, TimeUnit.SECONDS) }
  }

  override fun isRunning(): Boolean {
    return server != null
  }

  /** Right after the node id is claimed, which the hello needs, and before anything that sends. */
  override fun getPhase(): Int {
    return Int.MIN_VALUE + 1
  }

  /**
   * Brings the streams in line with the nodes that run: dials what is missing, drops what stopped, and measures
   * the way to every peer.
   */
  fun meet(running: List<RunningNode>) {
    val peers = running.filter { it.nodeId != self.nodeId && it.linkEndpoint != null }
    for (peer in peers) {
      channels.know(LinkPeer(peer.nodeId, peer.incarnation))
      LinkStream.entries.forEach { stream -> dialOnce(peer, stream) }
    }

    val runningIds = peers.mapTo(HashSet()) { it.nodeId }
    channels.reachable().filter { it.nodeId !in runningIds }.forEach { channels.closeOutbound(it.nodeId, "node ${it.nodeId} stopped") }
    channels.reachable().forEach { probe(it.nodeId) }
  }

  private fun dialOnce(peer: RunningNode, stream: LinkStream) {
    val lane = laneOf(peer.nodeId, stream)
    if (lanes.containsKey(lane)) return

    val address = addressOf(peer) ?: return
    val channel = NettyChannelBuilder.forAddress(address)
      .usePlaintext()
      .withOption(ChannelOption.CONNECT_TIMEOUT_MILLIS, config.connectTimeout.toMillis().toInt())
      .directExecutor()
      .maxInboundMessageSize(config.maxFrameBytes)
      .keepAliveTime(KEEP_ALIVE_SECONDS, TimeUnit.SECONDS)
      .keepAliveTimeout(KEEP_ALIVE_SECONDS / 2, TimeUnit.SECONDS)
      .keepAliveWithoutCalls(true)
      .build()
    if (lanes.putIfAbsent(lane, channel) != null) {
      channel.shutdownNow()
      return
    }

    val target = LinkPeer(peer.nodeId, peer.incarnation)
    val outbound = LinkOutbound(target, stream, self, proof, channels, dispatch, traffic) {
      // A crashed node stays listed until it starts again, so a stream that never came up is the usual case for it.
      lanes.remove(lane, channel)
      channel.shutdownNow()
    }
    // No deadline: the stream lives as long as both nodes do. Without wait-for-ready it fails at once when the
    // peer cannot be reached.
    val options = CallOptions.DEFAULT.withOnReadyThreshold(config.maxQueuedBytes)
    ClientCalls.asyncBidiStreamingCall(channel.newCall(LinkService.OPEN, options), outbound)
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
        // The connection may be alive while the node behind it is stuck; only an answer shows it works.
        LOG.warn { "Node $nodeId does not answer on the link: ${failure.message}" }
        channels.closeOutbound(nodeId, "node $nodeId does not answer")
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

    val connection = channels.outbound(to, stream)
    if (connection == null) {
      traffic.refused(LinkTraffic.Refusal.NOT_CONNECTED)
      return false
    }

    val bytes = LinkWire.encode(frame)
    if (!connection.write(bytes)) {
      // Closed, not skipped: a stream with a hole in it is worse than one that starts anew.
      LOG.warn { "Node $to does not keep up on $stream; closing that stream" }
      traffic.refused(LinkTraffic.Refusal.BACKLOG)
      connection.close("node $to does not keep up")
      return false
    }
    traffic.sent(to, stream, bytes.size)

    return true
  }

  private fun toSelf(frame: LinkFrame) {
    val me = self.peer()
    dispatch.received(me, frame) { answer -> dispatch.received(me, answer) {} }
  }

  private fun laneOf(nodeId: Int, stream: LinkStream): Int {
    return nodeId * LinkStream.entries.size + stream.ordinal
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }
    private val NOTHING = ByteArray(0)
    const val KEEP_ALIVE_SECONDS = 10L
    const val STOP_SECONDS = 2L
  }
}
