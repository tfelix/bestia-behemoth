package net.bestia.zone.cluster.harness

import net.bestia.zone.cluster.harness.PlayerAtTheBorder.Companion.WAIT
import net.bestia.zone.cluster.presence.PlayersOfOtherNodes
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.worldevent.persistence.StoredRift
import net.bestia.zone.worldevent.rift.RiftGate
import net.bestia.zone.worldevent.rift.Rifts
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.TestInstance
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals

/** A rift that one node forms on the other node's ground is run by the node that owns the ground. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BorderRiftTest {

  private lateinit var world: SplitWorld
  private lateinit var player: PlayerAtTheBorder

  @BeforeAll
  fun start() {
    world = SplitWorld()
    player = PlayerAtTheBorder(world)
    await().atMost(WAIT).until { world.east.bean<PlayersOfOtherNodes>().nodeOf(player.accountId) == SplitWorld.WEST_NODE_ID }
  }

  @AfterAll
  fun stop() {
    world.close()
  }

  @Test
  fun `the gate of a rift stands only on the node that owns its ground, and falls when another node ends the rift`() {
    val voxel = world.west.bean<net.bestia.zone.world.WorldService>().config.voxelSize
    val east = player.acrossTheBorder
    val now = world.west.bean<BestiaClock>().now().absoluteSecond

    // Off the tick, as the director forms it: the knot gets its id from the database.
    val rift = run {
      val rifts = world.west.bean<Rifts>()
      val knot = rifts.formKnot(east.x * voxel, east.y * voxel, provinceIndex = 0, now = now, opensAt = now)
      // Opened by hand: a knot on ground without mana would dissolve.
      knot.phase = StoredRift.Phase.OPEN
      knot.stage = 1
      knot.collapsesAtSecond = now + FAR
      knot.nextWaveAtSecond = now + FAR
      rifts.saveAll(listOf(knot))
      knot
    }

    await().atMost(RIFT_WAIT).until { gatesOn(world.east, rift.id) == 1 }
    assertEquals(0, gatesOn(world.west, rift.id))
    await().atMost(WAIT).until {
      world.onTick(world.west) { world.west.bean<Rifts>().phaseOf(rift.id) } == StoredRift.Phase.OPEN
    }

    world.onTick(world.west) {
      val rifts = world.west.bean<Rifts>()
      val known = rifts.active().first { it.id == rift.id }
      known.phase = StoredRift.Phase.DISSOLVED
      rifts.saveAll(listOf(known))
    }

    await().atMost(RIFT_WAIT).until { gatesOn(world.east, rift.id) == 0 }
    assertEquals(StoredRift.Phase.DISSOLVED, world.onTick(world.east) { world.east.bean<Rifts>().phaseOf(rift.id) })
  }

  private fun gatesOn(node: ZoneNode, riftId: Long): Int {
    return world.onTick(node) {
      var count = 0
      query(RiftGate::class).each { _ -> if (get<RiftGate>().riftId == riftId) count++ }
      count
    }
  }

  private companion object {
    /** The rift system runs once a minute. */
    val RIFT_WAIT: Duration = Duration.ofSeconds(150)

    const val FAR = 100_000_000L
  }
}
