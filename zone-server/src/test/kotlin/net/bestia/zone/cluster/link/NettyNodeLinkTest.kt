package net.bestia.zone.cluster.link

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.cluster.ClusterConfig
import net.bestia.zone.cluster.ClusterNodeStore.RunningNode
import net.bestia.zone.cluster.NodeRegistration
import net.bestia.zone.config.ZoneConfig
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterEach
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Two links of one process, talking over real sockets on this machine. */
class NettyNodeLinkTest {

  private val started = ArrayList<Node>()

  private inner class Node(val nodeId: Int, val incarnation: Long, secret: String = SECRET) {
    val heard = CopyOnWriteArrayList<Pair<LinkPeer, ByteArray>>()
    var answer: (ByteArray) -> CompletableFuture<ByteArray> = { CompletableFuture.completedFuture(it) }
    val meters = SimpleMeterRegistry()

    private val receiver = object : LinkReceiver {
      override val topic = LinkTopic.ECHO

      override fun receive(from: LinkPeer, payload: ByteArray) {
        heard += from to payload
      }
    }
    private val responder = object : LinkResponder {
      override val topic = LinkTopic.ECHO

      override fun answer(from: LinkPeer, payload: ByteArray): CompletableFuture<ByteArray> {
        return answer(payload)
      }
    }

    val link: NettyNodeLink

    init {
      val zone = ZoneConfig(bestiaBaseSlotCount = 1, bestiaMaxSlotCount = 1, jwtAuthSecretKey = "secret", shardId = nodeId)
      val registration = mockk<NodeRegistration> { every { this@mockk.incarnation } returns this@Node.incarnation }
      val cluster = ClusterConfig(
        link = LinkConfig(
          enabled = true,
          endpoint = "set after the start",
          bindAddress = "127.0.0.1",
          port = 0,
          secret = secret,
          callTimeout = Duration.ofMillis(500),
        )
      )
      val traffic = LinkTraffic(meters)

      link = NettyNodeLink(LinkSelf(zone, registration), LinkDispatch(listOf(receiver), listOf(responder), cluster, traffic), traffic, cluster)
      link.start()
      started += this
    }

    fun row(): RunningNode {
      return RunningNode(nodeId, incarnation, "127.0.0.1:${link.port}")
    }
  }

  @AfterEach
  fun stopAll() {
    started.forEach { it.link.stop() }
  }

  private fun connect(vararg nodes: Node) {
    val rows = nodes.map { it.row() }

    nodes.forEach { it.link.meet(rows) }
    await().atMost(WAIT).until { nodes.all { node -> node.link.connectedPeers().size == nodes.size - 1 } }
  }

  @Test
  fun `a message crosses the socket with the sender's start number`() {
    val one = Node(1, incarnation = 3)
    val two = Node(2, incarnation = 5)
    connect(one, two)

    assertTrue(one.link.send(2, LinkTopic.ECHO, byteArrayOf(4, 2)))

    await().atMost(WAIT).until { two.heard.isNotEmpty() }
    val (from, payload) = two.heard.single()
    assertEquals(LinkPeer(1, incarnation = 3), from)
    assertContentEquals(byteArrayOf(4, 2), payload)
    assertEquals(setOf(LinkPeer(2, incarnation = 5)), one.link.connectedPeers())
  }

  @Test
  fun `messages arrive in the order they were sent`() {
    val one = Node(1, incarnation = 1)
    val two = Node(2, incarnation = 1)
    connect(one, two)

    repeat(MANY) { number -> one.link.send(2, LinkTopic.ECHO, byteArrayOf((number % 100).toByte())) }

    await().atMost(WAIT).until { two.heard.size == MANY }
    assertEquals(List(MANY) { it % 100 }, two.heard.map { it.second.single().toInt() })
  }

  @Test
  fun `a call gets its answer, also a late and a large one`() {
    val one = Node(1, incarnation = 1)
    val two = Node(2, incarnation = 1)
    connect(one, two)
    val later = CompletableFuture<ByteArray>()
    two.answer = { later }

    val call = one.link.call(2, LinkTopic.ECHO, ByteArray(1))
    assertFalse(call.isDone)
    val large = ByteArray(LARGE) { it.toByte() }
    later.complete(large)

    assertContentEquals(large, call.get(5, TimeUnit.SECONDS))
  }

  @Test
  fun `a call fails with the reason of the other node`() {
    val one = Node(1, incarnation = 1)
    val two = Node(2, incarnation = 1)
    connect(one, two)
    two.answer = { CompletableFuture.failedFuture(IllegalStateException("the den is gone")) }

    val failure = assertFailsWith<ExecutionException> { one.link.call(2, LinkTopic.ECHO, ByteArray(0)).get(5, TimeUnit.SECONDS) }

    assertIs<LinkCallFailedException>(failure.cause)
    assertTrue("the den is gone" in failure.cause!!.message!!)
  }

  @Test
  fun `a node reaches itself without a socket`() {
    val one = Node(1, incarnation = 1)

    assertTrue(one.link.send(1, LinkTopic.ECHO, byteArrayOf(9)))
    assertContentEquals(byteArrayOf(9), one.link.call(1, LinkTopic.ECHO, byteArrayOf(9)).get(1, TimeUnit.SECONDS))
    assertEquals(LinkPeer(1, incarnation = 1), one.heard.single().first)
  }

  @Test
  fun `a node with another secret is refused`() {
    val one = Node(1, incarnation = 1)
    val stranger = Node(2, incarnation = 1, secret = "not the cluster's secret")

    stranger.link.meet(listOf(one.row()))

    Thread.sleep(SETTLE_MILLIS)
    assertEquals(emptySet(), stranger.link.connectedPeers())
    assertFalse(stranger.link.send(1, LinkTopic.ECHO, ByteArray(1)))
    assertEquals(emptyList(), one.heard)
  }

  @Test
  fun `an address that belongs to another node by now is not used`() {
    val one = Node(1, incarnation = 1)
    val two = Node(2, incarnation = 1)

    one.link.meet(listOf(RunningNode(nodeId = 7, incarnation = 1, "127.0.0.1:${two.link.port}")))

    Thread.sleep(SETTLE_MILLIS)
    assertEquals(emptySet(), one.link.connectedPeers())
  }

  @Test
  fun `a newer start of a node replaces the older one, which is then refused`() {
    val one = Node(1, incarnation = 1)
    val oldTwo = Node(2, incarnation = 1)
    val newTwo = Node(2, incarnation = 2)
    connect(one, oldTwo)

    val rows = listOf(one.row(), newTwo.row())
    await().atMost(WAIT).until {
      one.link.meet(rows)
      one.link.connectedPeers() == setOf(LinkPeer(2, incarnation = 2))
    }

    oldTwo.link.meet(listOf(one.row()))
    Thread.sleep(SETTLE_MILLIS)
    assertEquals(emptySet(), oldTwo.link.connectedPeers())
  }

  @Test
  fun `a peer that stops fails the calls that wait for it and is no longer reached`() {
    val one = Node(1, incarnation = 1)
    val two = Node(2, incarnation = 1)
    connect(one, two)
    two.answer = { CompletableFuture() }
    val call = one.link.call(2, LinkTopic.ECHO, ByteArray(0))

    two.link.stop()

    val failure = assertFailsWith<ExecutionException> { call.get(5, TimeUnit.SECONDS) }
    assertIs<LinkCallFailedException>(failure.cause)
    await().atMost(WAIT).until { one.link.connectedPeers().isEmpty() }
    assertFalse(one.link.send(2, LinkTopic.ECHO, ByteArray(1)))
  }

  @Test
  fun `a node that stopped in order is dropped, and found again when it is back`() {
    val one = Node(1, incarnation = 1)
    val two = Node(2, incarnation = 1)
    connect(one, two)

    one.link.meet(listOf(one.row()))
    await().atMost(WAIT).until { one.link.connectedPeers().isEmpty() }

    one.link.meet(listOf(one.row(), two.row()))
    await().atMost(WAIT).until { one.link.connectedPeers().isNotEmpty() }
  }

  @Test
  fun `every look measures the way to a peer`() {
    val one = Node(1, incarnation = 1)
    val two = Node(2, incarnation = 1)
    connect(one, two)

    one.link.meet(listOf(one.row(), two.row()))

    await().atMost(WAIT).until { one.meters.timer("zone.link.round.trip", "peer", "2").count() >= 1 }
    assertEquals(1.0, one.meters.get("zone.link.peers").gauge().value())
  }

  @Test
  fun `a peer that stops answering is cut off`() {
    val one = Node(1, incarnation = 1)
    val two = Node(2, incarnation = 1)
    connect(one, two)
    two.answer = { CompletableFuture() }

    one.link.meet(listOf(one.row(), two.row()))

    await().atMost(WAIT).until { one.link.connectedPeers().isEmpty() }
    assertEquals(0, one.meters.find("zone.link.round.trip").timer()?.count() ?: 0)
  }

  private companion object {
    const val SECRET = "the cluster's secret"
    const val MANY = 2000
    const val LARGE = 1024 * 1024
    const val SETTLE_MILLIS = 500L
    val WAIT: Duration = Duration.ofSeconds(5)
  }
}
