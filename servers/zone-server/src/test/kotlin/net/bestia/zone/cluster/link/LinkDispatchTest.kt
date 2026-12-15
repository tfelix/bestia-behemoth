package net.bestia.zone.cluster.link

import net.bestia.zone.cluster.ClusterConfig
import java.time.Duration
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs

class LinkDispatchTest {

  private val cluster = ClusterConfig(link = LinkConfig(callTimeout = Duration.ofMillis(100)))
  private val dispatch = LinkDispatch(emptyList(), emptyList(), cluster, LinkTraffic())

  @Test
  fun `a call that gets no answer fails after the timeout`() {
    val call = dispatch.openCall(to = 2, LinkTopic.ECHO)

    val failure = assertFailsWith<ExecutionException> { call.answer.get(2, TimeUnit.SECONDS) }

    assertIs<TimeoutException>(failure.cause)
  }

  @Test
  fun `a lost connection fails the calls that wait on it and no others`() {
    val toTwo = dispatch.openCall(to = 2, LinkTopic.ECHO)
    val toThree = dispatch.openCall(to = 3, LinkTopic.ECHO)

    dispatch.peerLost(nodeId = 2, LinkStream.CALLS)

    assertIs<LinkCallFailedException>(assertFailsWith<ExecutionException> { toTwo.answer.get() }.cause)
    assertFalse(toThree.answer.isDone)
  }

  @Test
  fun `only the node that was asked can answer a call`() {
    val call = dispatch.openCall(to = 2, LinkTopic.ECHO)

    dispatch.received(LinkPeer(3, 1), LinkFrame.Response(call.id, failure = null, byteArrayOf(6))) {}
    assertFalse(call.answer.isDone)

    dispatch.received(LinkPeer(2, 1), LinkFrame.Response(call.id, failure = null, byteArrayOf(7))) {}
    assertContentEquals(byteArrayOf(7), call.answer.get())
  }

  @Test
  fun `two beans for one topic are refused`() {
    val twice = List(2) { LinkEcho() }

    assertFailsWith<IllegalArgumentException> {
      LinkDispatch(emptyList(), twice, cluster, LinkTraffic()).afterSingletonsInstantiated()
    }
  }
}
