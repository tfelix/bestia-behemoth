package net.bestia.zone.cluster.move

import net.bestia.zone.ecs.core.World
import net.bestia.zone.movement.ecs.Position
import io.github.oshai.kotlinlogging.KotlinLogging
import io.micrometer.core.instrument.MeterRegistry
import net.bestia.zone.cluster.CellOwnerStore
import net.bestia.zone.cluster.CellTable
import net.bestia.zone.cluster.CellUnload
import net.bestia.zone.cluster.ClusterConfig
import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.cluster.WorldCells
import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkResponder
import net.bestia.zone.cluster.link.LinkSelf
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.cluster.link.NodeLink
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.geometry.CellSet
import net.bestia.zone.persistence.AsyncJobExecutor
import org.springframework.stereotype.Component
import java.nio.ByteBuffer
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Gives a move group of this node to another running node. The steps keep one rule: at no moment two nodes
 * simulate a cell, and what is saved is saved before the other node reads it.
 *
 * 1. The other node says that it takes cells.
 * 2. This node stops simulating the cells and writes what stood in them. Players stay for now.
 * 3. The cell table names the other node. From here on the move is done, whatever fails later.
 * 4. The other node loads the cells and answers.
 * 5. This node reads the table, and its players on that ground are handed over like at any border.
 *
 * Between 2 and 5 the ground is empty for the players on it: they move, but no bestia does.
 */
@Component
class CellMove(
  private val store: CellOwnerStore,
  private val table: CellTable,
  private val owned: OwnedCells,
  private val worldCells: WorldCells,
  private val unload: CellUnload,
  private val adoption: CellAdoption,
  private val writes: AsyncJobExecutor,
  private val world: WorldView,
  private val link: NodeLink,
  private val self: LinkSelf,
  private val config: ClusterConfig,
  meters: MeterRegistry,
) : LinkResponder {

  private val moved = meters.counter("zone.cells.moved")
  private val failed = meters.counter("zone.cells.move.failed")
  private val seconds = meters.timer("zone.cells.move.duration")

  /** One move at a time: each one waits for all writes of this node. */
  private val mover = Executors.newSingleThreadExecutor { Thread(it, "zone-cell-move").apply { isDaemon = true } }

  override val topic = LinkTopic.CELL_MOVE_ORDER

  /** From any node and any thread. @return what happened, for the one who asked */
  fun request(group: Int, toNodeId: Int): CompletableFuture<String> {
    if (!config.nodeRegistration) {
      return CompletableFuture.completedFuture("This node shares its world with no other node.")
    }
    val owner = table.ownerOf(group)
      ?: return CompletableFuture.completedFuture("No node owns cell $group.")
    if (owner == self.nodeId) {
      return CompletableFuture.supplyAsync({ give(group, toNodeId) }, mover)
    }

    val order = ByteBuffer.allocate(2 * Int.SIZE_BYTES).putInt(group).putInt(toNodeId).array()
    return link.call(owner, LinkTopic.CELL_MOVE_ORDER, order)
      .thenApply { "Node $owner, which owns group $group, started to move it. Its log tells how it went." }
      .exceptionally { "Node $owner, which owns the group, did not answer: ${it.message}" }
  }

  /** For the balancer, from any node. The node [fromNodeId] picks the group itself: only it knows what stands where. */
  fun requestShed(fromNodeId: Int, toNodeId: Int, share: Double): CompletableFuture<String> {
    if (fromNodeId == self.nodeId) {
      return CompletableFuture.supplyAsync({ shed(toNodeId, share) }, mover)
    }

    val order = ByteBuffer.allocate(2 * Int.SIZE_BYTES + Double.SIZE_BYTES).putInt(PICK_A_GROUP).putInt(toNodeId).putDouble(share).array()
    return link.call(fromNodeId, LinkTopic.CELL_MOVE_ORDER, order)
      .thenApply { "Node $fromNodeId started to give ground to node $toNodeId." }
      .exceptionally { "Node $fromNodeId did not answer: ${it.message}" }
  }

  internal fun shed(toNodeId: Int, share: Double): String {
    val rows = store.all()
    val groupOf = rows.associate { it.cell to it.moveGroup }
    val wholeHere = rows.groupBy { it.moveGroup }.filterValues { cells -> cells.all { it.nodeId == self.nodeId } }.keys
    val entities = onTick { entitiesByGroup(this, groupOf) }
    val theirs = rows.filter { it.nodeId == toNodeId }.mapTo(HashSet()) { it.cell }
    val touching = rows.filter { it.moveGroup in wholeHere && worldCells.neighboursOf(it.cell).any(theirs::contains) }
      .mapTo(HashSet()) { it.moveGroup }

    val group = GroupChoice.pick(wholeHere.associateWith { entities[it] ?: 0 }, touching::contains, share)
      ?: return "Node ${self.nodeId} has no group that fits ${(share * 100).toInt()} % of its load."

    return give(group, toNodeId)
  }

  private fun entitiesByGroup(world: World, groupOf: Map<Int, Int>): Map<Int, Int> {
    val counts = HashMap<Int, Int>()
    world.query(Position::class).each { _ ->
      val group = groupOf[worldCells.of(get<Position>().toVec3L())] ?: return@each
      counts.merge(group, 1, Int::plus)
    }

    return counts
  }

  /** Answered at once: a move takes longer than a call may. */
  override fun answer(from: LinkPeer, payload: ByteArray): CompletableFuture<ByteArray> {
    val order = ByteBuffer.wrap(payload)
    val group = order.getInt()
    val toNodeId = order.getInt()
    val share = if (group == PICK_A_GROUP) order.getDouble() else 0.0
    mover.execute {
      try {
        val outcome = if (group == PICK_A_GROUP) shed(toNodeId, share) else give(group, toNodeId)
        LOG.info { "Asked by zone node ${from.nodeId}: $outcome" }
      } catch (e: Exception) {
        LOG.error(e) { "Could not move group $group to zone node $toNodeId" }
      }
    }

    return CompletableFuture.completedFuture(ByteArray(0))
  }

  /** Off the tick, on the mover thread. */
  internal fun give(group: Int, toNodeId: Int): String {
    val cells = store.all().filter { it.moveGroup == group }
    val refusal = refusalOf(group, cells.map { it.nodeId }.toSet(), toNodeId)
    if (refusal != null) return refusal

    val started = System.nanoTime()
    // A group that is split over both nodes becomes whole on the other one.
    val leaving = cells.filter { it.nodeId == self.nodeId }.mapTo(HashSet()) { it.cell }
    val mine = table.cellsOf(self.nodeId)

    val given = adoption.whileLeaving(leaving) { saveAndGive(leaving, toNodeId) }
    if (given == null) {
      // The cells come back as they were saved so far, and the rest is still queued.
      failed.increment()
      LOG.error { "Move group $group was not saved in $SAVE_SECONDS s. It stays on zone node ${self.nodeId}" }
      takeBack(mine)
      return "The group was not saved in time. It stays on node ${self.nodeId}."
    }

    // Read here only once the other node runs the cells: until then this node keeps the players on them.
    val loaded = tell(toNodeId, CellAdoption.GIVEN) && awaitLoaded(toNodeId)
    table.refresh()

    moved.increment(given.cells.toDouble())
    seconds.record(System.nanoTime() - started, TimeUnit.NANOSECONDS)
    LOG.info {
      "Zone node ${self.nodeId} gave move group $group (${given.cells} cells, ${given.left.evicted} entities, ${given.left.played} of " +
        "players stay until handed over) to node $toNodeId"
    }

    return if (loaded) {
      "Group $group (${given.cells} cells) now runs on node $toNodeId."
    } else {
      "Group $group (${given.cells} cells) belongs to node $toNodeId, which did not confirm. It loads them at its next heartbeat."
    }
  }

  private class Given(val cells: Int, val left: CellUnload.Result)

  /** @return null when the cells were not saved in time; the table then still names this node */
  private fun saveAndGive(leaving: Set<Int>, toNodeId: Int): Given? {
    val left = onTick { unload.unload(this, CellSet.Of(leaving)) }
    if (!writes.awaitAllPending(SAVE_SECONDS)) return null

    return Given(store.give(leaving, self.nodeId, toNodeId), left)
  }

  private fun refusalOf(group: Int, owners: Set<Int>, toNodeId: Int): String? {
    return when {
      owners.isEmpty() -> "There is no move group $group. A group is named by its lowest cell."
      toNodeId == self.nodeId -> "Group $group already runs on node $toNodeId."
      self.nodeId !in owners -> "Node ${self.nodeId} owns nothing of group $group. Nodes $owners do."
      (owners - self.nodeId - toNodeId).isNotEmpty() -> "Group $group is split over the nodes $owners. Move it from each of them."
      link.connectedPeers().none { it.nodeId == toNodeId } -> "Node $toNodeId is not connected."
      !tell(toNodeId, CellAdoption.ASK) -> "Node $toNodeId takes no cells now."
      else -> null
    }
  }

  private fun awaitLoaded(nodeId: Int): Boolean {
    val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(LOAD_SECONDS)
    while (System.nanoTime() < deadline) {
      if (tell(nodeId, CellAdoption.LOADED)) return true
      Thread.sleep(ASK_AGAIN_MILLIS)
    }

    return false
  }

  private fun tell(nodeId: Int, what: ByteArray): Boolean {
    return try {
      link.call(nodeId, LinkTopic.CELLS_GIVEN, what).get(ANSWER_SECONDS, TimeUnit.SECONDS).contentEquals(CellAdoption.YES)
    } catch (e: Exception) {
      LOG.warn { "Zone node $nodeId did not answer about cells: ${e.message}" }
      false
    }
  }

  /** The table still names this node, so the same path that takes new cells loads them again. */
  private fun takeBack(mine: Set<Int>) {
    try {
      adoption.adoptGained()
    } catch (e: Exception) {
      LOG.error(e) { "Zone node ${self.nodeId} could not load its cells again. A restart loads them." }
      owned.take(mine, worldCells.count)
    }
  }

  private fun <T> onTick(task: World.() -> T): T {
    val done = CompletableFuture<T>()
    world.post {
      try {
        done.complete(task())
      } catch (e: Exception) {
        done.completeExceptionally(e)
      }
    }

    return done.get(TICK_SECONDS, TimeUnit.SECONDS)
  }

  private companion object {
    val LOG = KotlinLogging.logger { }

    /** In an order, in place of a group: the node picks one itself. */
    const val PICK_A_GROUP = -1

    const val SAVE_SECONDS = 60L
    const val TICK_SECONDS = 30L

    const val ANSWER_SECONDS = 10L
    const val LOAD_SECONDS = 150L
    const val ASK_AGAIN_MILLIS = 250L
  }
}
