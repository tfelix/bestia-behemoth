package net.bestia.zone.cluster.watch

import io.mockk.every
import io.mockk.mockk
import net.bestia.worldgen.core.ChunkPos
import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.world.residency.ChunkResidency
import net.bestia.zone.world.stream.ChunkSubscriptionService
import net.bestia.zone.world.stream.OwedChunks
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RemoteWatchersTest {

  private val subscriptions = ChunkSubscriptionService(ChunkResidency())
  private val owned = mockk<OwnedCells> {
    every { ownsColumn(any(), any()) } returns true
    every { ownsColumn(NOT_MINE.x, NOT_MINE.y) } returns false
  }
  private var nanos = 0L
  private val owed = OwedChunks()
  private val sut = RemoteWatchers(subscriptions, owned, owed) { nanos }

  @Test
  fun `a watched chunk is owed to the account, which has a way back at once`() {
    sut.apply(VIEWER_NODE, ChunkWatch(ACCOUNT, MINE, holds = true))

    assertEquals(emptySet(), subscriptions.subscribersOf(MINE))
    assertEquals(VIEWER_NODE, sut.nodeOf(ACCOUNT))

    sendTheOwed()

    assertEquals(setOf(ACCOUNT), subscriptions.subscribersOf(MINE))
  }

  @Test
  fun `a chunk that is let go before it was sent is not sent any more`() {
    sut.apply(VIEWER_NODE, ChunkWatch(ACCOUNT, MINE, holds = true))
    sut.apply(VIEWER_NODE, ChunkWatch(ACCOUNT, MINE, holds = false))

    sendTheOwed()

    assertEquals(emptySet(), subscriptions.subscribersOf(MINE))
  }

  @Test
  fun `a watch for a chunk this node does not own is left out`() {
    sut.apply(VIEWER_NODE, ChunkWatch(ACCOUNT, NOT_MINE, holds = true))

    assertFalse(owed.isOwedTo(ACCOUNT))
    assertTrue(sut.isEmpty)
  }

  @Test
  fun `a watch that comes again sends the chunk again, as a second request of a player here does`() {
    val sentTimes = mutableListOf<ChunkPos>()
    subscriptions.onChunkSent { _, chunk -> sentTimes += chunk }

    sut.apply(VIEWER_NODE, ChunkWatch(ACCOUNT, MINE, holds = true))
    sut.apply(VIEWER_NODE, ChunkWatch(ACCOUNT, MINE, holds = true))
    sendTheOwed()
    sut.apply(VIEWER_NODE, ChunkWatch(ACCOUNT, MINE, holds = true))
    sendTheOwed()

    assertEquals(listOf(MINE, MINE), sentTimes)
  }

  @Test
  fun `the way back outlives the last chunk for a moment, so the vanish messages still arrive`() {
    sut.apply(VIEWER_NODE, ChunkWatch(ACCOUNT, MINE, holds = true))
    sendTheOwed()
    sut.apply(VIEWER_NODE, ChunkWatch(ACCOUNT, MINE, holds = false))

    assertEquals(emptySet(), subscriptions.subscribersOf(MINE))
    assertEquals(VIEWER_NODE, sut.nodeOf(ACCOUNT))

    nanos += 6_000_000_000L
    sut.apply(VIEWER_NODE, ChunkWatch(OTHER_ACCOUNT, MINE, holds = true))

    assertNull(sut.nodeOf(ACCOUNT))
  }

  @Test
  fun `an account that watches again keeps its way back`() {
    sut.apply(VIEWER_NODE, ChunkWatch(ACCOUNT, MINE, holds = true))
    sut.apply(VIEWER_NODE, ChunkWatch(ACCOUNT, MINE, holds = false))
    sut.apply(VIEWER_NODE, ChunkWatch(ACCOUNT, MINE, holds = true))

    nanos += 6_000_000_000L
    sut.apply(VIEWER_NODE, ChunkWatch(OTHER_ACCOUNT, MINE, holds = true))

    assertEquals(VIEWER_NODE, sut.nodeOf(ACCOUNT))
  }

  @Test
  fun `the players of a node that is gone are no subscribers any more`() {
    sut.apply(VIEWER_NODE, ChunkWatch(ACCOUNT, MINE, holds = true))
    sut.apply(OTHER_NODE, ChunkWatch(OTHER_ACCOUNT, MINE, holds = true))
    sendTheOwed()
    sut.apply(VIEWER_NODE, ChunkWatch(ACCOUNT, OTHER_OF_MINE, holds = true))

    sut.forgetNode(VIEWER_NODE)
    sendTheOwed()

    assertEquals(setOf(OTHER_ACCOUNT), subscriptions.subscribersOf(MINE))
    assertNull(sut.nodeOf(ACCOUNT))
  }

  @Test
  fun `a node that starts over holds nothing here, and its players are told what vanishes`() {
    val unsent = mutableListOf<ChunkPos>()
    subscriptions.onChunkUnsent { _, chunk -> unsent += chunk }
    sut.apply(VIEWER_NODE, ChunkWatch(ACCOUNT, MINE, holds = true))
    sendTheOwed()
    sut.apply(OTHER_NODE, ChunkWatch(OTHER_ACCOUNT, MINE, holds = true))
    sendTheOwed()
    sut.apply(VIEWER_NODE, ChunkWatch(ACCOUNT, OTHER_OF_MINE, holds = true))

    sut.startOver(VIEWER_NODE)
    sendTheOwed()

    assertEquals(listOf(MINE), unsent)
    assertEquals(setOf(OTHER_ACCOUNT), subscriptions.subscribersOf(MINE))
    assertEquals(emptySet(), subscriptions.subscribersOf(OTHER_OF_MINE))
    assertEquals(VIEWER_NODE, sut.nodeOf(ACCOUNT))
  }

  private fun sendTheOwed() {
    owed.serve(perAccount = 10) { accountId, chunk ->
      subscriptions.markSent(accountId, chunk)
      true
    }
  }

  private companion object {
    const val ACCOUNT = 7L
    const val OTHER_ACCOUNT = 8L
    const val VIEWER_NODE = 31
    const val OTHER_NODE = 33
    val MINE = ChunkPos(4, 4, 0)
    val OTHER_OF_MINE = ChunkPos(5, 4, 0)
    val NOT_MINE = ChunkPos(900, 4, 0)
  }
}
