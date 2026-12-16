package net.bestia.zone.cluster.harness

import net.bestia.worldgen.core.ChunkPos
import net.bestia.zone.aoi.EntityAOIService
import net.bestia.zone.battle.damage.DamageEntitySMSG
import net.bestia.zone.battle.ecs.damage.IncomingDamage
import net.bestia.zone.battle.ecs.damage.TakenDamage
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.cluster.harness.PlayerAtTheBorder.Companion.WAIT
import net.bestia.zone.ecs.core.Ghost
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.stream.ChunkEntityVisibility
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.MethodOrderer
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestMethodOrder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A bestia of one node stands at the border: the other node holds a copy of it and does not simulate that copy. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class BorderGhostTest {

  private lateinit var world: SplitWorld
  private lateinit var player: PlayerAtTheBorder
  private var blob: EntityId = 0L
  private lateinit var blobChunk: ChunkPos

  @BeforeAll
  fun start() {
    world = SplitWorld()
    player = PlayerAtTheBorder(world)
    val (spawned, chunk) = player.spawnBlobAcrossTheBorder()
    blob = spawned
    blobChunk = chunk
  }

  @AfterAll
  fun stop() {
    world.close()
  }

  @Test
  @Order(1)
  fun `a bestia at the border stands on the neighbour node as a ghost, where it is and as hurt as it is`() {
    await().atMost(WAIT).until { inTheWest { isGhost(blob) } }

    val original = world.onTick(world.east) { get(blob, Position::class)!!.toVec3L() to get(blob, Health::class)!!.max }
    val ghost = inTheWest { get(blob, Position::class)!!.toVec3L() to get(blob, Health::class)!!.max }
    assertEquals(original, ghost)
    assertEquals(SplitWorld.EAST_NODE_ID, inTheWest { get(blob, Ghost::class)!!.ownerNodeId })
  }

  @Test
  @Order(2)
  fun `the neighbour node does not simulate the ghost`() {
    val simulated = inTheWest { query(Position::class, Health::class).map { it } }

    assertFalse(blob in simulated)
  }

  @Test
  @Order(3)
  fun `the ghost can be found near its place, and only its owner shows it to a player who watches the chunk`() {
    player.standAtTheBorder()
    player.askFor(setOf(blobChunk))
    await().atMost(WAIT).until { player.isShown(blob) }

    val at = inTheWest { get(blob, Position::class)!!.toVec3L() }
    val near = inTheWest { world.west.bean<EntityAOIService>().queryEntitiesInCube(at, size = 4) }
    val shownByTheWest = inTheWest { world.west.bean<ChunkEntityVisibility>().residentsOf(blobChunk) }

    assertTrue(blob in near)
    assertFalse(blob in shownByTheWest, "the west node must not hold the ghost among what it shows to clients")
  }

  @Test
  @Order(4)
  fun `what happens to the bestia shows on its ghost`() {
    world.onTick(world.east) { get(blob, Health::class)!!.current = 1 }

    await().atMost(WAIT).until { inTheWest { get(blob, Health::class)?.current == 1 } }
  }

  @Test
  @Order(5)
  fun `a hit on the ghost hurts the bestia on the node that simulates it, which knows who hit`() {
    world.onTick(world.east) { get(blob, Health::class)!!.let { it.current = it.max } }
    val healthy = world.onTick(world.east) { get(blob, Health::class)!!.current }
    val attacker = player.spawnBlobAtHome()

    inTheWest {
      val staged = get(blob, IncomingDamage::class) ?: add(blob, IncomingDamage())
      staged.add(HIT, sourceEntity = attacker)
    }

    await().atMost(WAIT).until { world.onTick(world.east) { get(blob, Health::class)!!.current } < healthy }
    await().atMost(WAIT).until { inTheWest { get(blob, Health::class)!!.current } < healthy }
    val known = world.onTick(world.east) { isGhost(attacker) to get(blob, TakenDamage::class)?.mostRecentAttacker(withinMs = 60_000) }
    assertEquals(true to attacker, known)
  }

  @Test
  @Order(6)
  fun `a hit number the west raises about the ghost reaches the player through the owner`() {
    val hit = DamageEntitySMSG(blob, ATTACKER, attackId = 0, damage = 77, div = 1, skillLevel = 0, DamageEntitySMSG.DamageType.NORMAL)

    inTheWest { world.west.bean<OutMessageProcessor>().sendToObserversOf(this, blob, hit) }

    await().atMost(WAIT).until { player.shown.any { it.hasDamageEntity() && it.damageEntity.damage == 77 } }
  }

  @Test
  @Order(7)
  fun `the ghost goes when the bestia dies`() {
    world.onTick(world.east) { destroy(blob) }

    await().atMost(WAIT).until { inTheWest { !isAlive(blob) } }
  }

  @Test
  @Order(8)
  fun `the ghosts of a node that is gone go with it`() {
    val another = player.spawnBlobAcrossTheBorder().first
    await().atMost(WAIT).until { inTheWest { isGhost(another) } }

    world.stopEast()

    await().atMost(WAIT).until { inTheWest { !isAlive(another) } }
  }

  private companion object {
    const val HIT = 1
    const val ATTACKER = 424242L
  }

  private fun <T> inTheWest(read: net.bestia.zone.ecs.core.World.() -> T): T {
    return world.onTick(world.west, read)
  }
}
