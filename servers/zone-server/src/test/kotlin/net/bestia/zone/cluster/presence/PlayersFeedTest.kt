package net.bestia.zone.cluster.presence

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkStream
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.session.ConnectionInfoService
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlayersFeedTest {

  private var clock = 0L
  private var playing = mapOf<Long, Long>()
  private val sessions = mockk<ConnectionInfoService> {
    every { activeMasters() } answers { playing }
  }
  private val sent = mutableListOf<PlayersNews>()
  private var linkTakes = true
  private val link = mockk<NodeLink> {
    every { connectedPeers() } returns setOf(PEER)
    every { send(PEER.nodeId, LinkTopic.PLAYERS, any()) } answers {
      if (linkTakes) sent += PlayersNews.decode(thirdArg())
      linkTakes
    }
  }
  private val others = PlayersOfOtherNodes { clock }
  private val feed = PlayersFeed(sessions, link, others) { clock }

  @Test
  fun `a new peer is told every player, then only what changes`() {
    playing = mapOf(1L to 10L, 2L to 20L)
    feed.round()
    playing = mapOf(2L to 21L, 3L to 30L)
    feed.round()
    feed.round()

    assertEquals(2, sent.size)
    assertTrue(sent[0].isAll)
    assertEquals(mapOf(1L to 10L, 2L to 20L), sent[0].plays)
    assertEquals(mapOf(2L to 21L, 3L to 30L), sent[1].plays)
    assertEquals(setOf(1L), sent[1].gone)
  }

  @Test
  fun `what the link did not take is told again`() {
    playing = mapOf(1L to 10L)
    feed.round()
    playing = mapOf(1L to 10L, 2L to 20L)
    linkTakes = false
    feed.round()
    linkTakes = true
    feed.round()

    assertEquals(mapOf(2L to 20L), sent.last().plays)
  }

  @Test
  fun `every player is told again after a while, and to a peer that was lost`() {
    playing = mapOf(1L to 10L)
    feed.round()
    clock += PlayersFeed.ALL_NANOS
    feed.round()
    feed.peerLost(PEER.nodeId, LinkStream.REPLICATION)
    feed.round()

    assertEquals(listOf(true, true, true), sent.map { it.isAll })
  }

  @Test
  fun `a player that changed its node stays known on the new one`() {
    others.heard(32, PlayersNews(isAll = false, plays = mapOf(1L to 10L), gone = emptySet()))
    others.heard(33, PlayersNews(isAll = false, plays = mapOf(1L to 10L), gone = emptySet()))
    others.heard(32, PlayersNews(isAll = false, plays = emptyMap(), gone = setOf(1L)))

    assertEquals(33, others.nodeOf(1L))
    assertEquals(10L, others.masterOf(1L))
  }

  @Test
  fun `a whole list drops who is not on it, and a silent node loses its players`() {
    others.heard(32, PlayersNews(isAll = true, plays = mapOf(1L to 10L, 2L to 20L), gone = emptySet()))
    others.heard(32, PlayersNews(isAll = true, plays = mapOf(2L to 20L), gone = emptySet()))
    assertNull(others.nodeOf(1L))
    assertEquals(32, others.nodeOf(2L))

    clock += PlayersFeed.SILENT_NANOS + 1
    others.dropTheSilent(PlayersFeed.SILENT_NANOS)

    assertTrue(others.isEmpty)
  }

  private companion object {
    val PEER = LinkPeer(32, 1L)
  }
}
