package net.bestia.zone.world.stream

import io.mockk.every
import io.mockk.mockk
import net.bestia.worldgen.core.WorldConfig
import net.bestia.zone.ecs.core.World
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.ActivePlayer
import net.bestia.zone.movement.ecs.GroundHeight
import net.bestia.zone.movement.ecs.Grounded
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.residency.ChunkResidency
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** When a body that was just put into the world is set on the ground. */
class ChunkStreamGroundingTest {

  private var isGroundKnown = false

  private val residency = ChunkResidency()
  private val chunkService = mockk<ChunkService>(relaxed = true) {
    every { isReady } returns true
    every { config } returns WorldConfig(seed = 1L)
    every { normalise(any()) } answers { firstArg() }
    every { isGroundKnownAt(any(), any()) } answers { isGroundKnown }
  }
  private val system = ChunkStreamSystem(
    chunkService = chunkService,
    subscriptions = ChunkSubscriptionService(residency),
    residency = residency,
    inbox = ChunkStreamInbox(),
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

    assertFalse(world.has(creature, Grounded::class))
    assertEquals(5L, world.get(creature, Position::class)!!.z)

    isGroundKnown = true
    system.update(world, 0.05f)

    assertTrue(world.has(creature, Grounded::class))
    assertEquals(77L, world.get(creature, Position::class)!!.z)
  }

  @Test
  fun `a player stands on the ground from the first tick`() {
    val player = put { add(it, ActivePlayer) }

    system.update(world, 0.05f)

    assertEquals(77L, world.get(player, Position::class)!!.z)
  }
}
