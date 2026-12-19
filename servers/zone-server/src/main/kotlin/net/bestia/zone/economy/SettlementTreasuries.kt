package net.bestia.zone.economy

import net.bestia.zone.cluster.news.NodeNews
import net.bestia.zone.cluster.news.NewsListener
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.economy.persistence.SettlementTreasury
import net.bestia.zone.economy.persistence.SettlementTreasuryRepository
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.world.WorldRecreatedEvent
import net.bestia.zone.world.WorldService
import org.springframework.context.event.EventListener
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Service

/**
 * What every town holds. A town without a row has never moved and holds its fair share; once written, a row is
 * never dropped, so its coin cannot vanish with it.
 *
 * Tick-thread only. A change marks the town, and [flush] writes it later, keyed on the town so two writes cannot
 * land out of order.
 */
@Service
class SettlementTreasuries(
  private val repository: SettlementTreasuryRepository,
  private val worldService: WorldService,
  private val asyncJobExecutor: AsyncJobExecutor,
  /** Null on a node that is alone. */
  private val news: NodeNews? = null,
) : NewsListener<SettlementTreasuries.Held> {

  /** What a town holds after the node that keeps its books saved it. */
  data class Held(val settlement: Int, val treasury: Double)

  override val hears = Held::class

  override fun heard(news: Held) {
    mirror(news.settlement, news.treasury)
  }

  /** Takes the value without saving it: the town's books are another node's. */
  fun mirror(settlement: Int, treasury: Double) {
    held[settlement] = treasury
  }


  private val held = HashMap<Int, Double>()

  private val dirty = HashSet<Int>()

  fun of(settlement: Int, fairShare: Double): Double {
    return held[settlement] ?: fairShare
  }

  fun set(settlement: Int, treasury: Double) {
    if (held[settlement] == treasury) return

    held[settlement] = treasury
    dirty.add(settlement)
  }

  /** Towns with a row, including fallen ones whose coin still has to find its way out. */
  fun towns(): Set<Int> {
    return held.keys
  }

  fun loadAll() {
    val shapeVersion = worldService.record.shapeVersion
    val pipelineVersion = worldService.record.pipelineVersion

    val (valid, orphaned) = repository.findAll().partition {
      it.worldShapeVersion == shapeVersion && it.pipelineVersion == pipelineVersion
    }
    valid.forEach { held[it.settlement] = it.treasury }

    if (orphaned.isNotEmpty()) {
      // Settlement indices are dense and re-used, so a surviving row would be a different town's coin.
      repository.deleteAll(orphaned)
      LOG.warn { "${orphaned.size} settlement treasury row(s) do not belong to this world; discarded" }
    }

    LOG.info { "Loaded ${held.size} settlement treasury row(s)" }
  }

  fun flush() {
    if (dirty.isEmpty()) return

    val shapeVersion = worldService.record.shapeVersion
    val pipelineVersion = worldService.record.pipelineVersion
    for (settlement in dirty) {
      val row = SettlementTreasury(settlement, held.getValue(settlement), shapeVersion, pipelineVersion)
      asyncJobExecutor.submit(settlement.toLong()) { repository.save(row) }
      news?.tell(Held(settlement, row.treasury))
    }

    dirty.clear()
  }

  @EventListener
  @Order(WorldRecreatedEvent.ListenerOrder.RESERVE)
  fun handleWorldRecreated(event: WorldRecreatedEvent) {
    held.clear()
    dirty.clear()
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
