package net.bestia.zone.cluster.harness

import net.bestia.zone.bestia.BestiaCatalogue
import net.bestia.zone.cluster.CellOwnerStore
import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.cluster.WorldCells
import net.bestia.zone.cluster.harness.PlayerAtTheBorder.Companion.WAIT
import net.bestia.zone.cluster.move.CellMove
import net.bestia.zone.cluster.presence.PlayersOfOtherNodes
import net.bestia.zone.fixtures.HeavyFixturesFirst
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.spawn.BestiaEntitySpawner
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.TestInstance
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Ground changes its node, for good, while both nodes run and a player stands on it. */
@PlaysOnSplitWorld
@Order(HeavyFixturesFirst.LAST_OF_ITS_GROUP)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class LiveCellMoveTest {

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
  fun `a move group goes to a running node with the saved bestia in it and the player on it`() {
    val homeCell = world.west.bean<WorldCells>().of(player.home)
    val group = world.west.bean<CellOwnerStore>().all().first { it.cell == homeCell }.moveGroup
    world.west.bean<BestiaCatalogue>().learnset(BLOB)
    val spawner = world.west.bean<BestiaEntitySpawner>()
    val saved = world.onTick(world.west) { spawner.spawnMob(this, BLOB, player.home, persistent = true) }

    val answer = world.west.bean<CellMove>().request(group, SplitWorld.EAST_NODE_ID).get(MOVE_SECONDS, TimeUnit.SECONDS)

    assertTrue("now runs on node ${SplitWorld.EAST_NODE_ID}" in answer, answer)
    assertTrue(world.east.bean<OwnedCells>().owns(player.home))
    assertFalse(world.west.bean<OwnedCells>().owns(player.home))
    assertTrue(world.onTick(world.east) { isAlive(saved) && !isGhost(saved) }, "the saved bestia was not loaded by the east node")
    assertFalse(world.onTick(world.west) { isAlive(saved) && !isGhost(saved) }, "the west node still simulates the bestia")
    await().atMost(WAIT).until { world.east.bean<ConnectionInfoService>().hasActiveSession(player.accountId) }
    assertTrue(world.onTick(world.east) { isAlive(player.masterEntityId()) })
  }

  @Test
  fun `a node that is not connected gets no ground`() {
    val homeCell = world.west.bean<WorldCells>().of(player.home)
    val owner = if (world.west.bean<OwnedCells>().owns(player.home)) world.west else world.east

    val group = owner.bean<CellOwnerStore>().all().first { it.cell == homeCell }.moveGroup

    val answer = owner.bean<CellMove>().request(group, NO_SUCH_NODE).get(MOVE_SECONDS, TimeUnit.SECONDS)

    assertTrue("not connected" in answer, answer)
    assertTrue(owner.bean<OwnedCells>().owns(player.home))
  }

  private companion object {
    const val BLOB = 1L
    const val MOVE_SECONDS = 240L
    const val NO_SUCH_NODE = 77
  }
}
