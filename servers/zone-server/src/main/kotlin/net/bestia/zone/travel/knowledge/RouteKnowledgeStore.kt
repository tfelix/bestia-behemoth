package net.bestia.zone.travel.knowledge

import net.bestia.zone.cluster.news.NodeNews
import net.bestia.zone.cluster.news.NewsListener
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.travel.persistence.RouteBlockage
import net.bestia.zone.travel.persistence.RouteBlockageRepository
import net.bestia.zone.world.WorldService
import org.springframework.stereotype.Service
import java.time.Instant

/**
 * Keeps each master's [RouteKnowledge] across restarts: it is meant to last weeks. A creature's is not kept.
 *
 * Writes go through [AsyncJobExecutor] keyed on the master, so a blockage seen and then seen cleared cannot
 * land in the wrong order.
 */
@Service
class RouteKnowledgeStore(
  private val knowledge: RouteKnowledge,
  private val repository: RouteBlockageRepository,
  private val asyncJobExecutor: AsyncJobExecutor,
  private val worldService: WorldService,
  /** Null on a node that is alone. */
  private val news: NodeNews? = null,
) : NewsListener<RouteKnowledgeStore.Learned> {

  /** [lapsesAt] is null when the master saw the road open again. */
  data class Learned(val masterId: Long, val edge: Int, val lapsesAt: Instant?)

  override val hears = Learned::class

  override fun heard(news: Learned) {
    val knower = Knower.Player(news.masterId)
    if (news.lapsesAt != null) knowledge.restore(knower, news.edge, news.lapsesAt) else knowledge.restoreUsable(knower, news.edge)
  }


  init {
    knowledge.onLearned { knower, edge, lapsesAt ->
      if (knower is Knower.Player) {
        write(knower.masterId, edge, lapsesAt)
        news?.tell(Learned(knower.masterId, edge, lapsesAt))
      }
    }
  }

  /** Boot-time only. Rows of another world, or lapsed ones, are deleted rather than skipped. */
  fun loadAll() {
    val shapeVersion = worldService.record.shapeVersion
    val pipelineVersion = worldService.record.pipelineVersion

    val (valid, stale) = repository.findAll().partition {
      it.worldShapeVersion == shapeVersion && it.pipelineVersion == pipelineVersion &&
        !knowledge.isLapsed(it.lapsesAt)
    }

    valid.forEach { knowledge.restore(Knower.Player(it.id.masterId), it.id.edgeIndex, it.lapsesAt) }

    if (stale.isNotEmpty()) repository.deleteAll(stale)

    LOG.info { "Loaded ${valid.size} known route blockage(s), dropped ${stale.size}" }
  }

  private fun write(masterId: Long, edge: Int, lapsesAt: Instant?) {
    val key = RouteBlockage.Key(masterId, edge)

    if (lapsesAt == null) {
      asyncJobExecutor.submit(masterId) { repository.deleteById(key) }
      return
    }

    val row = RouteBlockage(
      id = key,
      lapsesAt = lapsesAt,
      worldShapeVersion = worldService.record.shapeVersion,
      pipelineVersion = worldService.record.pipelineVersion,
    )
    asyncJobExecutor.submit(masterId) { repository.save(row) }
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
