package net.bestia.zone.world.stream

import io.mockk.every
import io.mockk.mockk
import net.bestia.worldgen.core.WorldConfig
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.ActivePlayer
import net.bestia.zone.movement.ecs.GroundHeight
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.movement.ecs.Ungrounded
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.residency.ChunkResidency
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** When a body that was just put into the world is set on the ground. */
class ChunkStreamGroundingTest {

  private var isGroundKnown = false
  private var isArrivalReady = false

  private val residency = ChunkResidency()
  private val chunkService = mockk<ChunkService>(relaxed = true) {
    every { isReady } returns true
    every { config } returns WorldConfig(seed = 1L)
    every { normalise(any()) } answers { firstArg() }
    every { isGroundKnownAt(any(), any()) } answers { isGroundKnown }
    every { prepareArrival(any()) } answers { isArrivalReady }
  }
  private val inbox = ChunkStreamInbox()
  private val system = ChunkStreamSystem(
    chunkService = chunkService,
    subscriptions = ChunkSubscriptionService(residency),
    residency = residency,
    inbox = inbox,
    fanOut = mockk(relaxed = true),
    settings = ChunkStreamConfig(),
    workers = ChunkWorkers(pool = null),
    groundHeight = GroundHeight { 77L },
    carveYield = mockk(relaxed = true),
  )
  private val world: World = testWorld()

  private fun put(configure: World.(EntityId) -> Unit = {}): EntityId {
    return world.createEntity { id ->
      add(id, Position.fromVec3(Vec3L(100, 100, 5)))
      configure(id)
    }
  }

  @Test
  fun `a creature keeps its height until the ground is known`() {
    val creature = put()

    system.update(world, 0.05f)

    assertTrue(world.has(creature, Ungrounded::class))
    assertEquals(5L, world.get(creature, Position::class)!!.z)

    isGroundKnown = true
    system.update(world, 0.05f)

    assertFalse(world.has(creature, Ungrounded::class))
    assertEquals(77L, world.get(creature, Position::class)!!.z)
  }

  @Test
  fun `an entity that is on the ground already is not looked at again`() {
    val creature = put { remove(it, Ungrounded::class) }

    system.update(world, 0.05f)

    assertEquals(5L, world.get(creature, Position::class)!!.z)
  }

  private fun player(): EntityId {
    return put {
      add(it, ActivePlayer)
      add(it, Account(ACCOUNT_ID))
    }
  }

  private fun xOf(id: EntityId): Long {
    return world.get(id, Position::class)!!.x
  }

  @Test
  fun `a teleport happens once the ground at its end is ready, and the later of two counts`() {
    val player = player()
    inbox.offerTeleport(ChunkStreamInbox.Teleport(ACCOUNT_ID, 5_000, 100))
    system.update(world, 0.05f)
    inbox.offerTeleport(ChunkStreamInbox.Teleport(ACCOUNT_ID, 6_000, 100))
    system.update(world, 0.05f)
    assertEquals(100L, xOf(player))

    isArrivalReady = true
    system.update(world, 0.05f)
    assertEquals(6_000L, xOf(player))
  }

  @Test
  fun `a teleport to ground that never gets ready happens all the same`() {
    val player = player()
    inbox.offerTeleport(ChunkStreamInbox.Teleport(ACCOUNT_ID, 5_000, 100))

    repeat(60) { system.update(world, 0.05f) }

    assertEquals(5_000L, xOf(player))
  }

  @Test
  fun `a player stands on the ground from the first tick`() {
    val player = player()

    system.update(world, 0.05f)

    assertEquals(77L, world.get(player, Position::class)!!.z)
  }

  private companion object {
    const val ACCOUNT_ID = 1L
  }
}
