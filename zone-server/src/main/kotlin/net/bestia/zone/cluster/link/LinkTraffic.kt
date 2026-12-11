package net.bestia.zone.cluster.link

import io.micrometer.core.instrument.Counter
import io.micrometer.core.instrument.Gauge
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.Timer
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * What this node sends to and takes from each peer. Tagged by peer: there are at most a few hundred nodes.
 * The default registry serves tests that build a link by hand.
 */
@Component
class LinkTraffic(private val registry: MeterRegistry = SimpleMeterRegistry()) {

  private val lanes = ConcurrentHashMap<Int, Lane>()
  private val roundTrips = ConcurrentHashMap<Int, Timer>()

  private val refusals = Refusal.entries.associateWith { reason ->
    Counter.builder("zone.link.refused")
      .tag("reason", reason.name.lowercase())
      .description("Link messages that were not sent, by why")
      .register(registry)
  }

  private val failedCalls = Counter.builder("zone.link.calls.failed")
    .description("Link calls that ended without an answer")
    .register(registry)

  fun sent(to: Int, stream: LinkStream, bytes: Int) {
    val lane = laneOf(to, stream)
    lane.sent.increment()
    lane.sentBytes.increment(bytes.toDouble())
  }

  fun received(from: Int, stream: LinkStream, bytes: Int) {
    val lane = laneOf(from, stream)
    lane.received.increment()
    lane.receivedBytes.increment(bytes.toDouble())
  }

  fun refused(reason: Refusal) {
    refusals.getValue(reason).increment()
  }

  fun callFailed() {
    failedCalls.increment()
  }

  /** An echo went to [peer] and came back. */
  fun roundTrip(peer: Int, nanos: Long) {
    val timer = roundTrips.computeIfAbsent(peer) {
      Timer.builder("zone.link.round.trip")
        .tag("peer", peer.toString())
        .description("Time of an echo call to a peer and back")
        .publishPercentileHistogram()
        .register(registry)
    }
    timer.record(nanos, TimeUnit.NANOSECONDS)
  }

  fun watchPeers(count: () -> Int) {
    Gauge.builder("zone.link.peers") { count().toDouble() }
      .description("Nodes this node can send to")
      .register(registry)
  }

  private fun laneOf(peer: Int, stream: LinkStream): Lane {
    return lanes.computeIfAbsent(peer * LinkStream.entries.size + stream.ordinal) { Lane(peer, stream) }
  }

  enum class Refusal {
    NOT_CONNECTED,

    /** The peer reads slower than this node writes. */
    BACKLOG,
  }

  private inner class Lane(peer: Int, stream: LinkStream) {
    val sent = counter("zone.link.messages", "out", peer, stream)
    val received = counter("zone.link.messages", "in", peer, stream)
    val sentBytes = counter("zone.link.bytes", "out", peer, stream)
    val receivedBytes = counter("zone.link.bytes", "in", peer, stream)

    private fun counter(name: String, direction: String, peer: Int, stream: LinkStream): Counter {
      return Counter.builder(name)
        .tag("peer", peer.toString())
        .tag("stream", stream.name.lowercase())
        .tag("direction", direction)
        .description("Link frames and their bytes between this node and a peer")
        .register(registry)
    }
  }
}
