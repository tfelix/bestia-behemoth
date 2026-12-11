package net.bestia.zone.cluster.link

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.cluster.ClusterConfig
import net.bestia.zone.cluster.NodeRegistration
import net.bestia.zone.config.ZoneConfig
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class InMemoryNodeLinkTest {

  private val hub = InMemoryLinkHub()
  private val meters = SimpleMeterRegistry()

  private val heardByTwo = ArrayList<Pair<LinkPeer, ByteArray>>()
  private var answerOfTwo: (ByteArray) -> ByteArray = { it }

  private val one = node(ONE, incarnation = 3)
  private val two = node(
    TWO,
    incarnation = 5,
    receivers = listOf(object : LinkReceiver {
      override val topic = LinkTopic.ECHO

      override fun receive(from: LinkPeer, payload: ByteArray) {
        heardByTwo += from to payload
      }
    }),
    responders = listOf(object : LinkResponder {
      override val topic = LinkTopic.ECHO

      override fun answer(from: LinkPeer, payload: ByteArray): CompletableFuture<ByteArray> {
        return CompletableFuture.completedFuture(answerOfTwo(payload))
      }
    }),
  )

  private fun node(
    nodeId: Int,
    incarnation: Long,
    receivers: List<LinkReceiver> = emptyList(),
    responders: List<LinkResponder> = emptyList(),
  ): InMemoryNodeLink {
    val zone = ZoneConfig(bestiaBaseSlotCount = 1, bestiaMaxSlotCount = 1, jwtAuthSecretKey = "secret", shardId = nodeId)
    val registration = mockk<NodeRegistration> { every { this@mockk.incarnation } returns incarnation }
    val traffic = LinkTraffic(if (nodeId == ONE) meters else SimpleMeterRegistry())
    val cluster = ClusterConfig(link = LinkConfig(callTimeout = Duration.ofMillis(200)))

    return InMemoryNodeLink(hub, LinkSelf(zone, registration), LinkDispatch(receivers, responders, cluster, traffic), traffic)
  }

  @Test
  fun `a message reaches the receiver of its topic with the sender's start number`() {
    assertTrue(one.send(TWO, LinkTopic.ECHO, byteArrayOf(4, 2)))

    val (from, payload) = heardByTwo.single()
    assertEquals(LinkPeer(ONE, incarnation = 3), from)
    assertContentEquals(byteArrayOf(4, 2), payload)
  }

  @Test
  fun `a message to a node that is not there is refused`() {
    assertFalse(one.send(NOBODY, LinkTopic.ECHO, ByteArray(1)))

    assertEquals(1.0, meters.counter("zone.link.refused", "reason", "not_connected").count())
  }

  @Test
  fun `a message nothing receives harms nobody`() {
    assertTrue(two.send(ONE, LinkTopic.ECHO, ByteArray(1)))
  }

  @Test
  fun `a call returns the answer of the other node`() {
    answerOfTwo = { payload -> payload.reversedArray() }

    val answer = one.call(TWO, LinkTopic.ECHO, byteArrayOf(1, 2, 3)).get(1, TimeUnit.SECONDS)

    assertContentEquals(byteArrayOf(3, 2, 1), answer)
  }

  @Test
  fun `a call fails with the reason when the responder throws`() {
    answerOfTwo = { throw IllegalStateException("the den is gone") }

    val failure = assertFailsWith<ExecutionException> { one.call(TWO, LinkTopic.ECHO, ByteArray(0)).get(1, TimeUnit.SECONDS) }

    assertIs<LinkCallFailedException>(failure.cause)
    assertTrue("the den is gone" in failure.cause!!.message!!)
    assertEquals(1.0, meters.counter("zone.link.calls.failed").count())
  }

  @Test
  fun `a call fails when nothing answers its topic`() {
    val failure = assertFailsWith<ExecutionException> { two.call(ONE, LinkTopic.ECHO, ByteArray(0)).get(1, TimeUnit.SECONDS) }

    assertIs<LinkCallFailedException>(failure.cause)
  }

  @Test
  fun `a call to a node that is not there fails at once`() {
    val call = one.call(NOBODY, LinkTopic.ECHO, ByteArray(0))

    assertTrue(call.isCompletedExceptionally)
  }

  @Test
  fun `a node that left is no longer reached`() {
    two.leave()

    assertFalse(one.send(TWO, LinkTopic.ECHO, ByteArray(1)))
    assertEquals(emptySet(), one.connectedPeers())
  }

  @Test
  fun `a node sees the others as peers and reaches itself`() {
    assertEquals(setOf(LinkPeer(TWO, incarnation = 5)), one.connectedPeers())
    assertTrue(two.send(TWO, LinkTopic.ECHO, ByteArray(1)))
    assertEquals(LinkPeer(TWO, incarnation = 5), heardByTwo.single().first)
  }

  @Test
  fun `frames and bytes are counted per peer`() {
    one.send(TWO, LinkTopic.ECHO, ByteArray(10))

    val tags = arrayOf("peer", "$TWO", "stream", "calls", "direction", "out")
    assertEquals(1.0, meters.counter("zone.link.messages", *tags).count())
    val frame = LinkWire.encode(LinkFrame.Message(LinkTopic.ECHO, ByteArray(10)))
    assertEquals(frame.size.toDouble(), meters.counter("zone.link.bytes", *tags).count())
  }

  private companion object {
    const val ONE = 1
    const val TWO = 2
    const val NOBODY = 9
  }
}
