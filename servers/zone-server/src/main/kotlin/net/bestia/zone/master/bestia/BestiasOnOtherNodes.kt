package net.bestia.zone.master.bestia

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import org.springframework.stereotype.Component
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.nio.ByteBuffer
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/**
 * Asks every connected node. The row of a bestia says where it stood when it was last saved, not who simulates
 * it now, and a cluster has few nodes.
 */
@Component
class BestiasOnOtherNodes(
  private val link: NodeLink,
) {

  /**
   * Waits for the answers, so never call it on the tick. A node that does not answer in time is left out.
   */
  fun of(masterId: Long): List<BestiaSighting> {
    val question = ByteBuffer.allocate(Long.SIZE_BYTES).putLong(masterId).array()
    val asked = link.connectedPeers().associate { it.nodeId to link.call(it.nodeId, LinkTopic.BESTIAS_OF_MASTER, question) }
    val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(WAIT_MILLIS)

    return asked.flatMap { (nodeId, answer) -> read(nodeId, answer, deadline) }
  }

  private fun read(nodeId: Int, answer: CompletableFuture<ByteArray>, deadlineNanos: Long): List<BestiaSighting> {
    return try {
      decode(answer.get((deadlineNanos - System.nanoTime()).coerceAtLeast(0), TimeUnit.NANOSECONDS))
    } catch (e: Exception) {
      LOG.warn { "Node $nodeId did not tell its bestias: ${e.message}" }
      emptyList()
    }
  }

  private fun decode(answer: ByteArray): List<BestiaSighting> {
    return DataInputStream(ByteArrayInputStream(answer)).use { input ->
      List(input.readInt()) { BestiaSighting.readFrom(input) }
    }
  }

  private companion object {
    val LOG = KotlinLogging.logger { }

    /** A player waits for the list. A slow node costs it the live view of its bestias there, not the list. */
    const val WAIT_MILLIS = 2_000L
  }
}
