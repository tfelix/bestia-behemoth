package net.bestia.zone.cluster.ghost

import io.mockk.every
import io.mockk.mockk
import net.bestia.worldgen.core.ChunkPos
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.ecs.codec.EntityCodec
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.world.stream.ChunkEntityVisibility
import java.nio.ByteBuffer
import kotlin.test.Test
import kotlin.test.assertEquals

class GhostFeedTest {

  private val world = testWorld()
  private val sent = mutableListOf<String>()
  private var neighbourIsThere = true
  private val link = mockk<NodeLink> {
    every { send(NEIGHBOUR, any(), any()) } answers {
      if (neighbourIsThere) sent += describe(secondArg(), thirdArg())
      neighbourIsThere
    }
  }

  /** The border runs along x = [BORDER_X]: an entity east of it is seen by the neighbour. */
  private val band = mockk<GhostBand> {
    every { hasNeighbours() } returns true
    every { neighboursAt(any(), any()) } answers { if (firstArg<Int>() >= BORDER_X) setOf(NEIGHBOUR) else emptySet() }
  }
  private val standing = mockk<ChunkEntityVisibility> {
    every { chunkAt(any()) } answers { firstArg<Vec3L>().let { ChunkPos(it.x.toInt(), it.y.toInt(), 0) } }
  }
  private val residents = BorderResidents { world, found ->
    world.query(Position::class).each { id -> found(id, get<Position>().toVec3L()) }
  }
  private var nanos = 0L
  private val sut = GhostFeed(band, listOf(residents), emptyList(), EntityCodec(emptyList()), standing, link) { nanos }

  private val blob = world.createEntity { id ->
    add(id, Position(BORDER_X.toLong(), 0, 0))
    add(id, Health(7, 9))
  }

  @Test
  fun `an entity at the border is shown to the neighbour once while nothing changes`() {
    sut.send(world)
    sut.send(world)

    assertEquals(listOf("image $blob"), sent)
  }

  @Test
  fun `an entity away from the border is shown to nobody`() {
    world.get(blob, Position::class)!!.x = BORDER_X - 1L

    sut.send(world)

    assertEquals(emptyList(), sent)
  }

  @Test
  fun `a change is shown in the next round`() {
    sut.send(world)
    world.get(blob, Health::class)!!.current = 3

    sut.send(world)

    assertEquals(listOf("image $blob", "image $blob"), sent)
  }

  @Test
  fun `an unchanged entity is shown again after a while, so the neighbour keeps its ghost`() {
    sut.send(world)

    nanos += GhostFeed.REPEAT_NANOS
    sut.send(world)

    assertEquals(listOf("image $blob", "image $blob"), sent)
  }

  @Test
  fun `the neighbour hears when an entity leaves the border or the world`() {
    val wolf = world.createEntity { id -> add(id, Position(BORDER_X + 1L, 0, 0)) }
    sut.send(world)
    sent.clear()

    world.get(blob, Position::class)!!.x = BORDER_X - 1L
    world.destroy(wolf)
    sut.send(world)

    assertEquals(setOf("gone $blob", "gone $wolf"), sent.toSet())
  }

  @Test
  fun `an image that could not be sent goes out in the next round`() {
    neighbourIsThere = false
    sut.send(world)

    neighbourIsThere = true
    sut.send(world)

    assertEquals(listOf("image $blob"), sent)
  }

  @Test
  fun `an entity shown on demand is shown at once and for as long as it is pinned, wherever it stands`() {
    world.get(blob, Position::class)!!.x = 0

    sut.showNow(world, NEIGHBOUR, blob)
    sut.send(world)
    nanos += GhostFeed.REPEAT_NANOS
    sut.send(world)

    assertEquals(listOf("image $blob", "image $blob"), sent)

    nanos += GhostFeed.PINNED_NANOS
    sut.send(world)

    assertEquals("gone $blob", sent.last())
  }

  private fun describe(topic: LinkTopic, payload: ByteArray): String {
    return if (topic == LinkTopic.GHOST_IMAGE) "image ${GhostImage.decode(payload).entityId}" else "gone ${ByteBuffer.wrap(payload).long}"
  }

  private companion object {
    const val NEIGHBOUR = 32
    const val BORDER_X = 63
  }
}
