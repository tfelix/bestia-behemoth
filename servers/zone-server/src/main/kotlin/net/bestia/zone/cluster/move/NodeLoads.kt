package net.bestia.zone.cluster.move

import io.micrometer.core.instrument.MeterRegistry
import net.bestia.zone.cluster.CellTable
import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkReceiver
import net.bestia.zone.cluster.link.LinkSelf
import net.bestia.zone.cluster.link.LinkStream
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.LinkWatcher
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.config.SchedulingConfig
import net.bestia.zone.config.WorldRulesConfig
import net.bestia.zone.ecs.codec.ValueCodec
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** How busy every node is: this one measures itself every [ROUND_MILLIS] and tells the others. */
@Component
class NodeLoads(
  private val meters: MeterRegistry,
  private val table: CellTable,
  private val adoption: CellAdoption,
  private val link: NodeLink,
  private val self: LinkSelf,
  rules: WorldRulesConfig,
  private val nanoTime: () -> Long = System::nanoTime,
) : LinkReceiver, LinkWatcher {

  private class Heard(val load: NodeLoad, val atNanos: Long)

  private val budgetMillis = 1_000.0 / rules.tickRate
  private val ofOthers = ConcurrentHashMap<Int, Heard>()

  private var ticksBefore = 0L
  private var millisBefore = 0.0

  @Volatile
  private var own = NodeLoad(self.nodeId, 0.0, 0.0, 0, takesCells = false)

  override val topic = LinkTopic.NODE_LOAD

  /** This node and every node that told its load lately. */
  fun all(): List<NodeLoad> {
    val fresh = nanoTime() - STALE_NANOS
    return ofOthers.values.filter { it.atNanos - fresh > 0 }.map { it.load } + own
  }

  @Scheduled(fixedDelay = ROUND_MILLIS, scheduler = SchedulingConfig.CLUSTER_CLOCKS)
  fun round() {
    own = measure()
    val payload = ValueCodec.encode(own)
    link.connectedPeers().forEach { link.send(it.nodeId, LinkTopic.NODE_LOAD, payload) }
  }

  /** The mean tick since the last round, so one long tick long ago does not count for ever. */
  private fun measure(): NodeLoad {
    val timer = meters.find("zone.tick.duration").tag("part", "total").timer()
    val ticks = timer?.count() ?: 0L
    val millis = timer?.totalTime(TimeUnit.MILLISECONDS) ?: 0.0
    val mean = if (ticks > ticksBefore) (millis - millisBefore) / (ticks - ticksBefore) else 0.0
    ticksBefore = ticks
    millisBefore = millis

    val runtime = Runtime.getRuntime()
    val heapShare = (runtime.totalMemory() - runtime.freeMemory()).toDouble() / runtime.maxMemory()

    return NodeLoad(self.nodeId, mean / budgetMillis, heapShare, table.cellsOf(self.nodeId).size, adoption.takesCells())
  }

  override fun receive(from: LinkPeer, payload: ByteArray) {
    ofOthers[from.nodeId] = Heard(ValueCodec.decode(payload) as NodeLoad, nanoTime())
  }

  override fun peerLost(nodeId: Int, stream: LinkStream) {
    if (stream == LinkStream.REPLICATION) ofOthers.remove(nodeId)
  }

  private companion object {
    const val ROUND_MILLIS = 10_000L

    /** Three rounds missed. */
    const val STALE_NANOS = 30_000_000_000L
  }
}
