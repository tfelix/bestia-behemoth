package net.bestia.zone.cluster.harness

import net.bestia.zone.worldevent.creature.EventOrders
import net.bestia.zone.cluster.harness.PlayerAtTheBorder.Companion.WAIT
import net.bestia.zone.cluster.presence.PlayersOfOtherNodes
import net.bestia.zone.entity.ecs.EventCreature
import net.bestia.zone.worldevent.creature.EventCreatureCensus
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.TestInstance
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The node that raised an event creature still knows it after the creature stepped onto another node's ground. */
@PlaysOnSplitWorld
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BorderEventCreatureTest {

  private lateinit var world: SplitWorld
  private lateinit var player: PlayerAtTheBorder

  @BeforeAll
  fun start() {
    world = SharedNodes.splitWorld()
    player = PlayerAtTheBorder(world)
    await().atMost(WAIT).until { world.east.bean<PlayersOfOtherNodes>().nodeOf(player.accountId) == SplitWorld.WEST_NODE_ID }
  }

  @AfterAll
  fun stop() {
    world.giveBack()
  }

  @Test
  fun `a creature handed to another node stays alive for its event, and is destroyed there when the event ends`() {
    val census = world.west.bean<EventCreatureCensus>()
    val creature = player.spawnBlobAtHome()
    world.onTick(world.west) { add(creature, EventCreature(EVENT, creature)) }

    player.putAcrossTheBorder(creature)
    // Asked all the way: at no moment the creature may look dead, or its event would pay out.
    await().atMost(WAIT).until {
      assertTrue(world.onTick(world.west) { census.isAlive(this, creature) }, "the creature looked dead on its way")
      world.onTick(world.east) { isAlive(creature) && !isGhost(creature) }
    }
    await().atMost(WAIT).until { world.onTick(world.west) { !isAlive(creature) || isGhost(creature) } }

    assertTrue(world.onTick(world.west) { census.isAlive(this, creature) })
    assertEquals(listOf(creature), world.onTick(world.west) { census.of(this, EVENT, creature) })
    assertEquals(player.acrossTheBorder.x, world.onTick(world.west) { census.positionOf(this, creature) }!!.x)

    world.onTick(world.west) { world.west.bean<EventOrders>().destroy(this, creature) }

    await().atMost(WAIT).until { world.onTick(world.east) { !isAlive(creature) } }
    await().atMost(WAIT).until { world.onTick(world.west) { !census.isAlive(this, creature) } }
  }

  private companion object {
    const val EVENT = "BorderTest"
  }
}
