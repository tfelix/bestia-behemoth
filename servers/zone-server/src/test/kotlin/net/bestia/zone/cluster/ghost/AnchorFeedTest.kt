package net.bestia.zone.cluster.ghost

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import net.bestia.zone.cluster.CellTable
import net.bestia.zone.cluster.WorldCells
import net.bestia.zone.cluster.link.LinkSelf
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.geometry.UndividedGround
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.world.anchor.DistantAnchors
import net.bestia.zone.world.anchor.SimulationAnchor
import kotlin.test.Test
import kotlin.test.assertEquals

class AnchorFeedTest {

  private val world = testWorld()
  private var clock = 0L
  private val distant = DistantAnchors()
  private val link = mockk<NodeLink> {
    every { send(any(), any(), any()) } returns true
  }
  private val band = mockk<GhostBand> {
    every { hasNeighbours() } returns true
  }

  /** Cell 1 is this node's, cell 2 the neighbour's. A player east of x = 0 is within reach of cell 2. */
  private val worldCells = mockk<WorldCells> {
    every { touching(any()) } answers { if (firstArg<UndividedGround.Ground>().x >= 0) setOf(1, 2) else setOf(1) }
  }
  private val cells = mockk<CellTable> {
    every { ownerOf(1) } returns SELF
    every { ownerOf(2) } returns NEIGHBOUR
  }
  private val self = mockk<LinkSelf> {
    every { nodeId } returns SELF
  }
  private val feed = AnchorFeed(band, cells, worldCells, self, link, distant) { clock }

  private fun player(at: Vec3L): Position {
    val position = Position.fromVec3(at)
    world.createEntity { id ->
      add(id, position)
      add(id, SimulationAnchor())
    }

    return position
  }

  @Test
  fun `a player near a neighbour's ground is told to that neighbour`() {
    player(Vec3L(100, 5, 7))
    val sent = slot<ByteArray>()
    every { link.send(NEIGHBOUR, LinkTopic.ANCHOR_POSITIONS, capture(sent)) } returns true

    feed.send(world)

    assertEquals(listOf(Vec3L(100, 5, 7)), AnchorFeed.decode(sent.captured))
  }

  @Test
  fun `a player far from every border is told to nobody`() {
    player(Vec3L(-5_000, 0, 0))

    feed.send(world)

    verify(exactly = 0) { link.send(any(), any(), any()) }
  }

  @Test
  fun `what did not change is said again only after a while`() {
    player(Vec3L(100, 0, 0))

    feed.send(world)
    feed.send(world)
    clock += GhostFeed.REPEAT_NANOS
    feed.send(world)

    verify(exactly = 2) { link.send(NEIGHBOUR, LinkTopic.ANCHOR_POSITIONS, any()) }
  }

  @Test
  fun `a neighbour is told once when the last player near it walked away`() {
    val position = player(Vec3L(100, 0, 0))
    feed.send(world)
    position.x = -5_000
    val sent = mutableListOf<ByteArray>()
    every { link.send(NEIGHBOUR, LinkTopic.ANCHOR_POSITIONS, capture(sent)) } returns true

    feed.send(world)
    feed.send(world)

    assertEquals(listOf(emptyList<Vec3L>()), sent.map(AnchorFeed::decode))
  }

  @Test
  fun `the players of a node that says nothing any more are forgotten`() {
    feed.heard(NEIGHBOUR, AnchorFeed.encode(listOf(Vec3L(1, 2, 3))))
    assertEquals(listOf(Vec3L(1, 2, 3)), distant.positions())

    clock += GhostMirror.KEPT_NANOS + 1
    feed.dropTheSilent()

    assertEquals(emptyList(), distant.positions())
  }

  private companion object {
    const val SELF = 31
    const val NEIGHBOUR = 32
  }
}
