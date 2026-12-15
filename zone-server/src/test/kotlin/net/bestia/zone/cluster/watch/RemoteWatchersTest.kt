package net.bestia.zone.cluster.watch

import io.mockk.every
import io.mockk.mockk
import net.bestia.worldgen.core.ChunkPos
import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.world.residency.ChunkResidency
import net.bestia.zone.world.stream.ChunkSubscriptionService
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RemoteWatchersTest {

  private val subscriptions = ChunkSubscriptionService(ChunkResidency())
  private val owned = mockk<OwnedCells> {
    every { ownsColumn(any(), any()) } returns true
    every { ownsColumn(NOT_MINE.x, NOT_MINE.y) } returns false
  }
  private var nanos = 0L
  private val sut = RemoteWatchers(subscriptions, owned) { nanos }

  @Test
  fun `a watched chunk has the account as a subscriber, and the account a way back`() {
    sut.apply(VIEWER_NODE, ChunkWatch(ACCOUNT, MINE, holds = true))

    assertEquals(setOf(ACCOUNT), subscriptions.subscribersOf(MINE))
    assertEquals(VIEWER_NODE, sut.nodeOf(ACCOUNT))
  }

  @Test
  fun `a watch for a chunk this node does not own is left out`() {
    sut.apply(VIEWER_NODE, ChunkWatch(ACCOUNT, NOT_MINE, holds = true))

    assertEquals(emptySet(), subscriptions.subscribersOf(NOT_MINE))
    assertTrue(sut.isEmpty)
  }

  @Test
  fun `a watch that comes twice counts once`() {
    val sentTimes = mutableListOf<ChunkPos>()
    subscriptions.onChunkSent { _, chunk -> sentTimes += chunk }

    sut.apply(VIEWER_NODE, ChunkWatch(ACCOUNT, MINE, holds = true))
    sut.apply(VIEWER_NODE, ChunkWatch(ACCOUNT, MINE, holds = true))

    assertEquals(listOf(MINE), sentTimes)
  }

  @Test
  fun `the way back outlives the last chunk for a moment, so the vanish messages still arrive`() {
    sut.apply(VIEWER_NODE, ChunkWatch(ACCOUNT, MINE, holds = true))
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

    sut.forgetNode(VIEWER_NODE)

    assertEquals(setOf(OTHER_ACCOUNT), subscriptions.subscribersOf(MINE))
    assertNull(sut.nodeOf(ACCOUNT))
  }

  private companion object {
    const val ACCOUNT = 7L
    const val OTHER_ACCOUNT = 8L
    const val VIEWER_NODE = 31
    const val OTHER_NODE = 33
    val MINE = ChunkPos(4, 4, 0)
    val NOT_MINE = ChunkPos(900, 4, 0)
  }
}
