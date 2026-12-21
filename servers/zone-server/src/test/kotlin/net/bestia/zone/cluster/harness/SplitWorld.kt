package net.bestia.zone.cluster.harness

import net.bestia.zone.cluster.CellTable
import net.bestia.zone.cluster.CellUnload
import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.cluster.WorldCells
import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.CellSet
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.scenarios.ScenarioDataSetup
import net.bestia.zone.util.EntityId
import net.bestia.zone.session.ClientInbound
import net.bestia.zone.session.ConnectionInfoService
import org.awaitility.Awaitility.await
import org.springframework.jdbc.core.JdbcTemplate
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/**
 * Two zone nodes that each simulate a part of one world. [west] starts alone and owns everything. [eastTakes]
 * then moves cells to a second node, which starts and loads them.
 *
 * Test classes share one through [SharedNodes.splitWorld] and call [giveBack] when done. A class that moves ground
 * for good makes its own and closes it.
 */
class SplitWorld : AutoCloseable {

  private val cluster = TestCluster("split-world")

  val west: ZoneNode = cluster.start(WEST_NODE_ID, "spring.jpa.hibernate.ddl-auto=create")

  lateinit var east: ZoneNode
    private set

  val isSplit: Boolean
    get() {
      return ::east.isInitialized
    }

  private var playersMade = 0
  private val players = ArrayList<PlayerAtTheBorder>()
  private val creatures = ArrayList<EntityId>()

  /**
   * What a move of cells does, by hand: [west] lets the cells go and saves what stood in them, the table names
   * the new owner, and [east] boots into them.
   */
  fun eastTakes(cells: Set<Int>) {
    val table = west.bean<CellTable>()
    west.bean<OwnedCells>().take(table.cellsOf(WEST_NODE_ID) - cells, west.bean<WorldCells>().count)
    onTick(west) { west.bean<CellUnload>().unload(this, CellSet.Of(cells)) }
    check(west.bean<AsyncJobExecutor>().awaitAllPending(SAVE_SECONDS)) { "The cells' state was not saved in time" }

    west.bean<JdbcTemplate>()
      .update("update cluster_cell set node_id = ?, epoch = epoch + 1 where cell in (${cells.joinToString()})", EAST_NODE_ID)
    table.refresh()

    startEast()
  }

  /** What a crash and Docker's restart of the node come to: it is gone with all it held in memory, then boots anew. */
  fun stopEast() {
    east.close()
  }

  fun startEast() {
    east = cluster.start(EAST_NODE_ID, "spring.jpa.hibernate.ddl-auto=none", "test.scenario-data=false")
    // Nodes read the table on their heartbeat; the test should not wait for one.
    east.bean<CellTable>().refresh()
  }

  /** A new account whose master has two bestias, so no test meets what another did to a player. */
  fun newPlayer(): ScenarioDataSetup.TestFixture.AccountData {
    val number = ++playersMade

    return west.bean<ScenarioDataSetup>().createPlayer(FIRST_ACCOUNT_ID + number, "borderer$number", bestias = 2)
  }

  fun joined(player: PlayerAtTheBorder) {
    players += player
  }

  fun raised(creature: EntityId) {
    creatures += creature
  }

  /** Readies the world for the next test class: a node the last one stopped runs again. */
  fun ready() {
    if (isSplit && !east.isRunning) startEast()
  }

  /** Takes the players of a test class and all they own or raised out of the world, for the next class. */
  fun giveBack() {
    val accounts = players.mapTo(HashSet()) { it.accountId }
    accounts.forEach { west.bean<ClientInbound>().disconnected(it) }

    val nodes = listOf(west, east).filter { it.isRunning }
    await().atMost(PlayerAtTheBorder.WAIT).until {
      nodes.none { node -> accounts.any { node.bean<ConnectionInfoService>().hasActiveSession(it) } }
    }
    nodes.forEach { node ->
      onTick(node) {
        val owned = query(Account::class).map { it }.filter { get(it, Account::class)?.accountId in accounts }
        (owned + creatures).filter { isAlive(it) && !isGhost(it) }.forEach { destroy(it) }
      }
    }
    players.clear()
    creatures.clear()
  }

  fun <T> onTick(node: ZoneNode, task: World.() -> T): T {
    val done = CompletableFuture<T>()
    node.bean<World>().post {
      try {
        done.complete(task())
      } catch (e: Throwable) {
        done.completeExceptionally(e)
      }
    }

    return done.get(TICK_SECONDS, TimeUnit.SECONDS)
  }

  override fun close() {
    if (::east.isInitialized) east.close()
    west.close()
  }

  companion object {
    const val WEST_NODE_ID = 31
    const val EAST_NODE_ID = 32

    /** Clear of the accounts of [ScenarioDataSetup]. */
    private const val FIRST_ACCOUNT_ID = 1_000L

    private const val SAVE_SECONDS = 60L
    private const val TICK_SECONDS = 30L
  }
}
