package net.bestia.zone.item.mining.deposit

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.worldgen.voxel.OreBlocks
import net.bestia.zone.item.persistence.PersistedOreDeposit
import net.bestia.zone.item.persistence.PersistedOreDepositRepository
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.persistence.UnwrittenKeys
import net.bestia.zone.world.WorldRecreatedEvent
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.stream.CarveTally
import net.bestia.zone.world.stream.ChunkService
import net.bestia.zone.world.stream.ChunkWorkers
import org.springframework.context.event.EventListener
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Service

/**
 * How much of each orebody has been dug out, and so which ones are exhausted.
 *
 * A body is counted the first time anybody breaks one of its blocks, on a chunk worker; one nobody touched costs
 * nothing. Exhausted is final: no deposit refills. Tick thread only, after [restoreAll].
 */
@Service
class OreDepositLedger(
  private val deposits: OreDeposits,
  private val census: OreDepositCensus,
  private val workers: ChunkWorkers,
  private val worldService: WorldService,
  private val repository: PersistedOreDepositRepository,
  private val asyncJobExecutor: AsyncJobExecutor,
) : CarveTally {

  private class Tally(var mined: Long, var total: Long?)

  private val tallies = HashMap<Long, Tally>()
  private val dirty = HashSet<Long>()
  private val unwritten = UnwrittenKeys<Long>()
  private val counting = HashSet<Long>()

  override fun restoreAll() {
    val shapeVersion = worldService.record.shapeVersion
    val pipelineVersion = worldService.record.pipelineVersion
    val (current, stale) = repository.findAll().partition {
      it.worldShapeVersion == shapeVersion && it.pipelineVersion == pipelineVersion
    }

    if (stale.isNotEmpty()) {
      repository.deleteAll(stale)
      LOG.warn { "Dropped ${stale.size} ore deposit tallies of another world or pipeline" }
    }

    tallies.clear()
    dirty.clear()
    current.forEach { row -> tallies[row.depositId] = Tally(row.mined, row.total) }
    tallies.filterValues { it.total == null }.keys.forEach(::startCount)

    LOG.info { "Restored ${tallies.size} ore deposit tallies" }
  }

  /** Counts every ore block [result] took out whole. */
  override fun record(result: ChunkService.CarveResult) {
    val voxelSize = worldService.config.voxelSize

    for (voxel in result.voxels) {
      if (!voxel.exhausted || !OreBlocks.isOre(voxel.priorBlock)) continue

      val deposit = deposits.depositAt((voxel.voxelX + 0.5) * voxelSize, (voxel.voxelY + 0.5) * voxelSize) ?: continue
      val tally = tallies.getOrPut(deposit.id) { Tally(0, null) }
      tally.mined++
      dirty += deposit.id
      if (tally.total == null) startCount(deposit.id)
    }
  }

  /** Ore blocks left in a body that has been counted; null for one nobody has dug into or not counted yet. */
  fun remaining(depositId: Long): Long? {
    val tally = tallies[depositId] ?: return null
    val total = tally.total ?: return null

    return (total - tally.mined).coerceAtLeast(0)
  }

  fun isExhausted(depositId: Long): Boolean {
    return remaining(depositId) == 0L
  }

  /** The share of [deposit] dug out, in `[0, 1]`. Against its tonnage until the real count is in. */
  fun minedShare(deposit: OreDeposit): Double {
    val tally = tallies[deposit.id] ?: return 0.0
    val total = tally.total?.toDouble() ?: deposit.expectedVoxels
    if (total <= 0.0) return 1.0

    return (tally.mined / total).coerceIn(0.0, 1.0)
  }

  /** Every body anybody has dug into: a handful, even on a busy server. */
  fun touched(): List<OreDeposit> {
    return tallies.keys.mapNotNull(deposits::byId)
  }

  /**
   * Writes every tally changed since the last call, and the ones the database refused then. Rides the terrain
   * journal, so both land together.
   */
  override fun flushDirty(): Int {
    dirty += unwritten.drain()
    if (dirty.isEmpty()) return 0

    val shapeVersion = worldService.record.shapeVersion
    val pipelineVersion = worldService.record.pipelineVersion
    val rows = dirty.mapNotNull { id ->
      tallies[id]?.let { PersistedOreDeposit(id, it.mined, it.total, shapeVersion, pipelineVersion) }
    }
    val written = dirty.toList()
    dirty.clear()

    asyncJobExecutor.submit(JOB_KEY) {
      unwritten.rememberOnFailure(written) { repository.saveAll(rows) }
    }

    return rows.size
  }

  private fun startCount(depositId: Long) {
    val deposit = deposits.byId(depositId) ?: return
    if (!counting.add(depositId)) return

    workers.submit(work = { census.count(deposit) }) { result ->
      counting -= depositId
      result
        .onSuccess { total ->
          tallies[depositId]?.let {
            it.total = total
            dirty += depositId
          }
        }
        .onFailure { e -> LOG.error(e) { "Ore deposit $depositId could not be counted; the next dig into it tries again" } }
    }
  }

  @EventListener
  @Order(WorldRecreatedEvent.ListenerOrder.ORE_DEPOSITS)
  fun handleWorldRecreated(event: WorldRecreatedEvent) {
    tallies.clear()
    dirty.clear()
    counting.clear()
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }

    const val JOB_KEY = "ore-deposits"
  }
}
