package net.bestia.zone.world.stream

import io.mockk.every
import io.mockk.mockk
import kotlin.test.assertTrue
import net.bestia.worldgen.core.ChunkPos
import net.bestia.worldgen.core.WorldConfig
import net.bestia.zone.aoi.EntityVisibility
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.world.residency.ChunkResidency
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ChunkEntityVisibilityTest {

  /** 32 voxels across and 256 tall, the defaults, so the boundaries below are the real ones. */
  private val config = WorldConfig(seed = 1L, widthCells = 128, heightCells = 128)

  private val chunkService = mockk<ChunkService> {
    every { config } returns this@ChunkEntityVisibilityTest.config
    // Identity: wrapping is ChunkService's business and is asserted where it lives.
    every { normalise(any()) } answers { firstArg() }
  }

  private val observer = 42L

  private val subscriptions = ChunkSubscriptionService(ChunkResidency())
  private val visibility = ChunkEntityVisibility(chunkService, subscriptions)

  /** Puts [accountId] in possession of [chunk]'s terrain, the way a served manifest would. */
  private fun hold(accountId: Long, chunk: ChunkPos) = subscriptions.markSent(accountId, chunk)

  @Test
  fun `a first sighting reads as a move out of nowhere`() {
    val move = visibility.reindex(1L, Vec3L(5, 5, 0))

    assertEquals(ChunkEntityVisibility.Transition(from = null, to = ChunkPos(0, 0, 0)), move)
    assertEquals(listOf(1L), visibility.residentsOf(ChunkPos(0, 0, 0)))
  }

  @Test
  fun `moving inside one chunk is not a transition`() {
    visibility.reindex(1L, Vec3L(5, 5, 0))

    assertNull(visibility.reindex(1L, Vec3L(6, 7, 0)), "still the same chunk, so nobody's view changed")
  }

  @Test
  fun `crossing a horizontal edge moves the entity between residency lists`() {
    visibility.reindex(1L, Vec3L(31, 5, 0))

    val move = visibility.reindex(1L, Vec3L(32, 5, 0))

    assertEquals(ChunkEntityVisibility.Transition(ChunkPos(0, 0, 0), ChunkPos(1, 0, 0)), move)
    assertEquals(emptyList(), visibility.residentsOf(ChunkPos(0, 0, 0)), "and the old chunk is emptied")
    assertEquals(listOf(1L), visibility.residentsOf(ChunkPos(1, 0, 0)))
  }

  @Test
  fun `climbing past a slab boundary is a transition too`() {
    // The reason visibility is keyed on the chunk rather than the column: a player 256 m below holds a
    // different slab, and must not be fed what is standing on the surface above them.
    visibility.reindex(1L, Vec3L(5, 5, 255))

    val move = visibility.reindex(1L, Vec3L(5, 5, 256))

    assertEquals(ChunkEntityVisibility.Transition(ChunkPos(0, 0, 0), ChunkPos(0, 0, 1)), move)
  }

  @Test
  fun `a negative coordinate floors rather than truncates`() {
    // Truncation would put x = -1 and x = 0 in the same chunk, so an entity stepping over the origin would
    // never be seen to change chunk.
    assertEquals(ChunkPos(-1, -1, -1), visibility.chunkAt(Vec3L(-1, -1, -1)))
  }

  @Test
  fun `forgetting an entity empties the chunk it was in`() {
    visibility.reindex(1L, Vec3L(5, 5, 0))
    visibility.reindex(2L, Vec3L(6, 6, 0))

    visibility.forgot(1L)

    assertEquals(listOf(2L), visibility.residentsOf(ChunkPos(0, 0, 0)))
    assertNull(visibility.chunkHolding(1L))
  }

  @Test
  fun `forgetting an entity that was never indexed is a no-op`() {
    visibility.forgot(99L)

    assertNull(visibility.chunkHolding(99L))
  }

  @Test
  fun `a chunk arriving hands its residents to the account that got it`() {
    visibility.moved(1L, Vec3L(5, 5, 0))
    visibility.moved(2L, Vec3L(6, 6, 0))
    visibility.drain()

    hold(observer, ChunkPos(0, 0, 0))

    assertEquals(
      listOf(EntityVisibility.Delivery(observer, appeared = listOf(1L, 2L), vanished = emptyList())),
      visibility.drain()
    )
  }

  @Test
  fun `walking into a held chunk appears to whoever holds it`() {
    hold(observer, ChunkPos(1, 0, 0))
    visibility.moved(1L, Vec3L(5, 5, 0))
    visibility.drain()

    visibility.moved(1L, Vec3L(32, 5, 0))

    assertEquals(
      listOf(EntityVisibility.Delivery(observer, appeared = listOf(1L), vanished = emptyList())),
      visibility.drain()
    )
  }

  @Test
  fun `walking out of a held chunk vanishes for whoever holds it`() {
    hold(observer, ChunkPos(0, 0, 0))
    visibility.moved(1L, Vec3L(5, 5, 0))
    visibility.drain()

    visibility.moved(1L, Vec3L(32, 5, 0))

    assertEquals(
      listOf(EntityVisibility.Delivery(observer, appeared = emptyList(), vanished = listOf(1L))),
      visibility.drain()
    )
  }

  /** Everything from chunk column 1 eastwards belongs to another node. */
  private fun splitTheWorld() {
    subscriptions.leaveForeignChunksTo(object : ForeignChunks {
      override fun isForeign(chunk: ChunkPos): Boolean {
        return chunk.x >= 1
      }

      override fun watch(accountId: Long, chunk: ChunkPos) = Unit
      override fun unwatch(accountId: Long, chunk: ChunkPos) = Unit
      override fun forgot(accountId: Long) = Unit
    })
  }

  @Test
  fun `stepping on another node's ground vanishes for nobody, and its viewers keep seeing it`() {
    splitTheWorld()
    hold(observer, ChunkPos(0, 0, 0))
    visibility.moved(1L, Vec3L(5, 5, 0))
    visibility.drain()

    visibility.moved(1L, Vec3L(32, 5, 0))

    assertEquals(emptyList(), visibility.drain())
    assertEquals(setOf(observer), visibility.observersOf(1L))
    assertEquals(setOf(observer), visibility.seenAcrossBorder(1L))
  }

  @Test
  fun `coming back from another node's ground is no news to who kept seeing it`() {
    splitTheWorld()
    hold(observer, ChunkPos(0, 0, 0))
    visibility.moved(1L, Vec3L(5, 5, 0))
    visibility.moved(1L, Vec3L(32, 5, 0))
    visibility.drain()

    visibility.moved(1L, Vec3L(31, 5, 0))

    assertEquals(emptyList(), visibility.drain())
    assertEquals(emptySet(), visibility.seenAcrossBorder(1L))
    assertEquals(setOf(observer), visibility.observersOf(1L))
  }

  @Test
  fun `crossing between two chunks the same account holds is nobody's news`() {
    hold(observer, ChunkPos(0, 0, 0))
    hold(observer, ChunkPos(1, 0, 0))
    visibility.moved(1L, Vec3L(5, 5, 0))
    visibility.drain()

    visibility.moved(1L, Vec3L(32, 5, 0))

    assertEquals(emptyList(), visibility.drain(), "the view is eleven chunks across, so this is most crossings")
  }

  @Test
  fun `a destroyed entity is withdrawn from what was queued about it`() {
    hold(observer, ChunkPos(0, 0, 0))
    visibility.moved(1L, Vec3L(5, 5, 0))

    visibility.forgot(1L)

    assertEquals(emptyList(), visibility.drain(), "a destroy sends its own vanish; this must not build a snapshot")
  }

  @Test
  fun `a reannounce hands back everything the account already holds`() {
    // The login race this exists for: the master and whatever stands beside it were announced while the
    // client was still building its game scene, and nothing ever says so again.
    hold(observer, ChunkPos(0, 0, 0))
    hold(observer, ChunkPos(1, 0, 0))
    visibility.moved(1L, Vec3L(5, 5, 0))
    visibility.moved(2L, Vec3L(35, 5, 0))
    visibility.drain()

    visibility.reannounce(observer)

    val delivery = visibility.drain().single()
    assertEquals(observer, delivery.accountId)
    // A set: the two stand in different chunks, and which of those the held-chunk scan reaches first is
    // nobody's business.
    assertEquals(setOf(1L, 2L), delivery.appeared.toSet())
    assertEquals(emptyList(), delivery.vanished)
  }

  @Test
  fun `a reannounce says nothing about a chunk the account does not hold`() {
    hold(observer, ChunkPos(0, 0, 0))
    visibility.moved(1L, Vec3L(5, 5, 0))
    visibility.moved(2L, Vec3L(35, 5, 0))
    visibility.drain()

    visibility.reannounce(observer)

    assertEquals(
      listOf(EntityVisibility.Delivery(observer, appeared = listOf(1L), vanished = emptyList())),
      visibility.drain(),
      "entity 2 stands in a chunk this account was never sent"
    )
  }

  @Test
  fun `a reannounce is served once`() {
    hold(observer, ChunkPos(0, 0, 0))
    visibility.moved(1L, Vec3L(5, 5, 0))
    visibility.drain()

    visibility.reannounce(observer)
    visibility.drain()

    assertEquals(emptyList(), visibility.drain())
  }

  @Test
  fun `a reannounce by an account holding nothing is not a delivery`() {
    visibility.moved(1L, Vec3L(5, 5, 0))

    visibility.reannounce(observer)

    assertEquals(emptyList(), visibility.drain())
  }

  @Test
  fun `an introduction reaches an entity in a chunk the account does not hold`() {
    visibility.moved(1L, Vec3L(5, 5, 0))

    visibility.introduce(observer, listOf(1L))

    assertEquals(
      listOf(EntityVisibility.Delivery(observer, appeared = listOf(1L), vanished = emptyList())),
      visibility.drain()
    )
    assertEquals(emptyList(), visibility.drain(), "and is served once")
  }

  @Test
  fun `an introduction skips an entity forgotten before the drain`() {
    visibility.moved(1L, Vec3L(5, 5, 0))

    visibility.introduce(observer, listOf(1L))
    visibility.forgot(1L)

    assertEquals(emptyList(), visibility.drain())
  }

  @Test
  fun `drain clears what it handed out`() {
    hold(observer, ChunkPos(0, 0, 0))
    visibility.moved(1L, Vec3L(5, 5, 0))

    assertEquals(1, visibility.drain().size)
    assertEquals(emptyList(), visibility.drain())
  }

  @Test
  fun `a concealed entity vanishes for everyone but whom it is kept visible to, and stays gone`() {
    val owner = 7L
    hold(observer, ChunkPos(0, 0, 0))
    hold(owner, ChunkPos(0, 0, 0))
    visibility.moved(1L, Vec3L(5, 5, 0))
    visibility.drain()

    visibility.conceal(1L, keepVisibleTo = setOf(owner))
    val hiding = visibility.drain()

    assertEquals(listOf(observer), hiding.filter { 1L in it.vanished }.map { it.accountId })
    assertEquals(setOf(owner), visibility.observersOf(1L))

    // A fresh subscription must not betray it either.
    hold(43L, ChunkPos(0, 0, 0))
    visibility.reannounce(43L)
    assertTrue(visibility.drain().none { 1L in it.appeared })
  }

  @Test
  fun `revealing brings it back for everyone who holds its chunk`() {
    hold(observer, ChunkPos(0, 0, 0))
    visibility.moved(1L, Vec3L(5, 5, 0))
    visibility.conceal(1L, keepVisibleTo = emptySet())
    visibility.drain()

    visibility.reveal(1L)

    assertEquals(listOf(observer), visibility.drain().filter { 1L in it.appeared }.map { it.accountId })
    assertEquals(setOf(observer), visibility.observersOf(1L))
  }

  @Test
  fun `a hunter is let see a concealed entity, and loses it again`() {
    hold(observer, ChunkPos(0, 0, 0))
    visibility.moved(1L, Vec3L(5, 5, 0))
    visibility.conceal(1L, keepVisibleTo = emptySet())
    visibility.drain()

    visibility.seeConcealed(1L, observer)
    assertEquals(listOf(observer), visibility.drain().filter { 1L in it.appeared }.map { it.accountId })
    assertEquals(setOf(observer), visibility.observersOf(1L))

    visibility.stopSeeingConcealed(1L, observer)
    assertEquals(listOf(observer), visibility.drain().filter { 1L in it.vanished }.map { it.accountId })
  }

  @Test
  fun `seeing an entity that is not concealed changes nothing`() {
    hold(observer, ChunkPos(0, 0, 0))
    visibility.moved(1L, Vec3L(5, 5, 0))
    visibility.drain()

    visibility.seeConcealed(1L, observer)
    visibility.stopSeeingConcealed(1L, observer)

    assertEquals(emptyList(), visibility.drain())
  }
}
