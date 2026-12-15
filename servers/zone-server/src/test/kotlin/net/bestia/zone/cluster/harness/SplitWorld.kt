package net.bestia.zone.cluster.harness

import net.bestia.zone.cluster.CellTable
import net.bestia.zone.cluster.CellUnload
import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.cluster.WorldCells
import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.CellSet
import net.bestia.zone.persistence.AsyncJobExecutor
import org.springframework.jdbc.core.JdbcTemplate
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/**
 * Two zone nodes that each simulate a part of one world. [west] starts alone and owns everything. [eastTakes]
 * then moves cells to a second node, which starts and loads them.
 */
class SplitWorld : AutoCloseable {

  private val cluster = TestCluster("split-world")

  val west: ZoneNode = cluster.start(WEST_NODE_ID, "spring.jpa.hibernate.ddl-auto=create")

  lateinit var east: ZoneNode
    private set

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

    private const val SAVE_SECONDS = 60L
    private const val TICK_SECONDS = 30L
  }
}
