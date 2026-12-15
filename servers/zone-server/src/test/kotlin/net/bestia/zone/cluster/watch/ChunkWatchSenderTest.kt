package net.bestia.zone.cluster.watch

import io.mockk.every
import io.mockk.mockk
import net.bestia.worldgen.core.ChunkPos
import net.bestia.zone.cluster.CellTable
import net.bestia.zone.cluster.WorldCells
import net.bestia.zone.cluster.link.LinkSelf
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.world.residency.ChunkResidency
import net.bestia.zone.world.stream.ChunkSubscriptionService
import kotlin.test.Test
import kotlin.test.assertEquals

class ChunkWatchSenderTest {

  private val subscriptions = ChunkSubscriptionService(ChunkResidency())
  private val sent = mutableListOf<String>()
  private var ownerIsThere = true
  private val link = mockk<NodeLink> {
    every { send(OWNER, any(), any()) } answers {
      if (ownerIsThere) sent += describe(secondArg(), thirdArg())
      ownerIsThere
    }
  }
  private val cells = mockk<CellTable> {
    every { ownerOf(FOREIGN_CELL) } returns OWNER
    every { ownerOf(OWN_CELL) } returns SELF
  }
  private val worldCells = mockk<WorldCells> {
    every { ofColumn(any(), any()) } returns OWN_CELL
    every { ofColumn(FOREIGN.x, FOREIGN.y) } returns FOREIGN_CELL
    every { ofColumn(FOREIGN_TOO.x, FOREIGN_TOO.y) } returns FOREIGN_CELL
  }
  private val self = mockk<LinkSelf> { every { nodeId } returns SELF }

  init {
    ChunkWatchSender(cells, worldCells, self, link, subscriptions, ShownEntities()).also { sut = it }
  }

  private lateinit var sut: ChunkWatchSender

  @Test
  fun `an owner that was away is told all watches anew, after it let go of the old ones`() {
    subscriptions.markSent(ACCOUNT, FOREIGN)
    subscriptions.markSent(ACCOUNT, OWN)
    sent.clear()

    sut.ownerIsBehind(OWNER)
    sut.tellAgain()

    assertEquals(listOf("start over", "watch $ACCOUNT $FOREIGN"), sent)
  }

  @Test
  fun `an owner that cannot be reached is told later`() {
    ownerIsThere = false
    subscriptions.markSent(ACCOUNT, FOREIGN)
    sut.tellAgain()
    assertEquals(emptyList(), sent)

    ownerIsThere = true
    sut.tellAgain()
    sut.tellAgain()

    assertEquals(listOf("start over", "watch $ACCOUNT $FOREIGN"), sent)
  }

  @Test
  fun `an owner that hears everything is not told twice`() {
    subscriptions.markSent(ACCOUNT, FOREIGN)
    sent.clear()

    sut.tellAgain()

    assertEquals(emptyList(), sent)
  }

  private fun describe(topic: LinkTopic, payload: ByteArray): String {
    if (topic == LinkTopic.CHUNK_WATCH_START_OVER) return "start over"

    val watch = ChunkWatch.decode(payload)
    return "${if (watch.holds) "watch" else "unwatch"} ${watch.accountId} ${watch.chunk}"
  }

  private companion object {
    const val SELF = 31
    const val OWNER = 32
    const val OWN_CELL = 1
    const val FOREIGN_CELL = 2
    const val ACCOUNT = 7L
    val OWN = ChunkPos(1, 1, 0)
    val FOREIGN = ChunkPos(70, 1, 0)
    val FOREIGN_TOO = ChunkPos(71, 1, 0)
  }
}
