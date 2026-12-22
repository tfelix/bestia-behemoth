package net.bestia.zone.cluster.move

import io.github.oshai.kotlinlogging.KotlinLogging
import io.micrometer.core.instrument.MeterRegistry
import net.bestia.zone.cluster.CellLoad
import net.bestia.zone.cluster.CellTable
import net.bestia.zone.cluster.ClusterConfig
import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.cluster.WorldCells
import net.bestia.zone.cluster.link.LinkPeer
import net.bestia.zone.cluster.link.LinkResponder
import net.bestia.zone.cluster.link.LinkSelf
import net.bestia.zone.cluster.link.LinkTopic
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.geometry.CellSet
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Loads the cells another node gave to this one while it runs. The cell table in the database is the truth: the
 * giving node calls here so it goes fast, but a node that missed the call finds its new cells at its next
 * heartbeat, see [lookForGained].
 */
@Component
class CellAdoption(
  private val table: CellTable,
  private val owned: OwnedCells,
  private val worldCells: WorldCells,
  private val cellLoad: CellLoad,
  private val world: WorldView,
  private val self: LinkSelf,
  private val config: ClusterConfig,
  meters: MeterRegistry,
) : LinkResponder {

  private val adopted = meters.counter("zone.cells.adopted")
  private val loader = Executors.newSingleThreadExecutor { Thread(it, "zone-cell-adoption").apply { isDaemon = true } }

  /** The boot loaders load what the node owns at its start. Before they are done, nothing is loaded a second way. */
  @Volatile
  private var isBooted = false

  /** Counted from the call on, so the giving node does not take a table this node has not read yet for "loaded". */
  private val givenAndNotLoaded = AtomicInteger()

  private val isLooking = AtomicBoolean()

  /** Cells on their way to another node. The table names this node for them until they are saved. */
  @Volatile
  private var leaving: Set<Int> = emptySet()

  override val topic = LinkTopic.CELLS_GIVEN

  @EventListener(ApplicationReadyEvent::class)
  fun booted() {
    isBooted = true
  }

  /**
   * Off the tick, one move at a time. This node stops simulating [cells], and [adoptGained] leaves them alone until
   * [move] is over. By then the table names their new owner, or the next [adoptGained] loads them here again.
   */
  fun <T> whileLeaving(cells: Set<Int>, move: () -> T): T {
    letGo(cells)
    try {
      return move()
    } finally {
      stopLeaving()
    }
  }

  /** Waits for a running [adoptGained]: that one ends by setting the cells the node held when it began. */
  @Synchronized
  private fun letGo(cells: Set<Int>) {
    leaving = cells
    val held = (owned.current() as? CellSet.Of)?.cells ?: table.cellsOf(self.nodeId)
    owned.take(held - cells, worldCells.count)
  }

  /** Waits too: a running [adoptGained] may have read the table before the cells were given. */
  @Synchronized
  private fun stopLeaving() {
    leaving = emptySet()
  }

  fun takesCells(): Boolean {
    return isBooted && config.simulatesWorld && config.nodeRegistration && !owned.ownsTheWholeWorld()
  }

  /**
   * [ASK] before the cells are given, [GIVEN] after, then [LOADED] until the answer is yes. Loading takes longer
   * than a call may, and it asks the database, so it has its own thread.
   */
  override fun answer(from: LinkPeer, payload: ByteArray): CompletableFuture<ByteArray> {
    val yes = when {
      payload.contentEquals(GIVEN) -> takesCells().also { if (it) startLoading() }
      payload.contentEquals(LOADED) -> hasLoadedItsCells()
      else -> takesCells()
    }

    return CompletableFuture.completedFuture(if (yes) YES else NO)
  }

  private fun startLoading() {
    givenAndNotLoaded.incrementAndGet()
    adoptOnLoader { givenAndNotLoaded.decrementAndGet() }
  }

  /**
   * For the heartbeat, which must not wait for a load: without a fresh heartbeat the tick stands still, and a load
   * waits for the tick. One look at a time, so a long load does not leave a queue of them behind.
   */
  fun lookForGained() {
    if (isLooking.compareAndSet(false, true)) adoptOnLoader { isLooking.set(false) }
  }

  private fun adoptOnLoader(whenDone: () -> Unit) {
    loader.execute {
      try {
        adoptGained()
      } catch (e: Exception) {
        LOG.error(e) { "Zone node ${self.nodeId} could not load the cells it was given. The next heartbeat tries again." }
      } finally {
        whenDone()
      }
    }
  }

  private fun hasLoadedItsCells(): Boolean {
    if (givenAndNotLoaded.get() > 0) return false
    val held = (owned.current() as? CellSet.Of)?.cells ?: return true

    return held.containsAll(table.cellsOf(self.nodeId) - leaving)
  }

  /** Off the tick and off the heartbeat, see [lookForGained]. @return false when this node cannot take cells now */
  @Synchronized
  fun adoptGained(): Boolean {
    if (!takesCells()) return false

    table.refresh()
    val mine = table.cellsOf(self.nodeId)
    val held = (owned.current() as? CellSet.Of)?.cells ?: return true
    val gained = mine - held - leaving
    if (gained.isEmpty()) return true

    val read = cellLoad.read(CellSet.Of(gained))
    val loaded = CompletableFuture<Unit>()
    world.post {
      try {
        // Cells the table took away are not let go here: that needs their state saved first, see CellMove.
        owned.take(held + gained, worldCells.count)
        read.into(this)
        loaded.complete(Unit)
      } catch (e: Exception) {
        loaded.completeExceptionally(e)
      }
    }
    loaded.get(LOAD_SECONDS, TimeUnit.SECONDS)
    adopted.increment(gained.size.toDouble())
    LOG.info { "Zone node ${self.nodeId} loaded ${gained.size} cells another node gave it: $gained" }

    return true
  }

  companion object {
    private val LOG = KotlinLogging.logger { }
    private const val LOAD_SECONDS = 120L

    val ASK = byteArrayOf(0)
    val GIVEN = byteArrayOf(1)
    val LOADED = byteArrayOf(2)
    val YES = byteArrayOf(1)
    val NO = byteArrayOf(0)
  }
}
