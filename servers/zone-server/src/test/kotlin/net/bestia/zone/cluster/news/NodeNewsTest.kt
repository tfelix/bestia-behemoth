package net.bestia.zone.cluster.news

import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import java.util.concurrent.CompletableFuture
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NodeNewsTest {

  /** A link to one other node that can break. What left is heard by [inbox], as that node would hear it. */
  private inner class BreakingLink : NodeLink {
    var peer: LinkPeer? = PEER
    val heard = ArrayList<NewsFrame>()
    val leftAsDropped = ArrayList<NewsFrame>()

    override fun send(to: Int, topic: LinkTopic, payload: ByteArray): Boolean {
      if (peer == null) return false

      val frame = NewsFrame.decode(payload)
      if (frame.tellsOfDroppedNews) leftAsDropped += frame else if (inbox.isNext(SENDER, frame)) heard += frame
      return true
    }

    override fun call(to: Int, topic: LinkTopic, payload: ByteArray): CompletableFuture<ByteArray> {
      throw UnsupportedOperationException()
    }

    override fun connectedPeers(): Set<LinkPeer> {
      return setOfNotNull(peer)
    }
  }

  private var nanos = 0L
  private var inbox = NewsInbox()
  private val link = BreakingLink()
  private val sut = NodeNews(link, { nanos }, maxKept = 3)

  @Test
  fun `news told while the link is broken arrive in order when it is back`() {
    sut.tell("one")
    link.peer = null
    sut.tell("two")
    sut.tell("three")

    link.peer = PEER
    later()
    sut.sendAgain()

    assertEquals(listOf(1L, 2L, 3L), link.heard.map { it.seq })
  }

  @Test
  fun `confirmed news are not sent again`() {
    sut.tell("one")
    sut.tell("two")
    confirm()

    later()
    sut.sendAgain()
    sut.tell("three")

    assertEquals(listOf(1L, 2L, 3L), link.heard.map { it.seq })
    assertTrue(inbox.takeConfirmations().single().upToSeq == 3L)
  }

  @Test
  fun `a node that starts anew gets a new stream and none of the old news`() {
    sut.tell("one")
    link.peer = null
    sut.tell("two")

    link.peer = PEER.copy(incarnation = 2)
    inbox = NewsInbox()
    later()
    sut.sendAgain()
    sut.tell("three")

    assertEquals(listOf(1L, 1L), link.heard.map { it.seq })
    assertEquals(2, link.heard.map { it.streamId }.distinct().size)
  }

  @Test
  fun `a node that was away for more news than are kept is told so`() {
    sut.tell("one")
    link.peer = null
    repeat(3) { sut.tell("more") }

    link.peer = PEER
    later()
    sut.sendAgain()

    assertEquals(1, link.heard.size)
    assertEquals(1, link.leftAsDropped.size)
  }

  private fun confirm() {
    inbox.takeConfirmations().forEach { sut.confirmed(PEER, it.streamId, it.upToSeq) }
  }

  private fun later() {
    nanos += NewsOutbox.SEND_AGAIN_AFTER_NANOS
  }

  private companion object {
    const val SENDER = 1
    val PEER = LinkPeer(nodeId = 2, incarnation = 1)
  }
}
