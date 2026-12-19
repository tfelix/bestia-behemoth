package net.bestia.zone.worldevent.contract

import net.bestia.zone.cluster.news.NodeNews
import net.bestia.zone.cluster.news.NewsListener
import org.springframework.stereotype.Service

/**
 * Who did what for each running world event, without anybody taking a contract: fighting its creatures, holding
 * its ground and the work of rituals at it count as they happen. Kills land on the tick, holding off it, so every method locks.
 */
@Service
class ContributionLedger(
  /** Null on a node that is alone. */
  private val news: NodeNews? = null,
) : NewsListener<ContributionLedger.News> {

  /** One node saves the ledger, so it has to know what was done on every node. */
  sealed class News {
    data class Added(val key: Key, val masterId: Long, val masterName: String, val axis: Axis, val points: Double) : News()

    data class Forgotten(val key: Key) : News()
  }

  override val hears = News::class

  override fun heard(news: News) {
    when (news) {
      is News.Added -> restore(news.key, news.masterId, news.masterName, news.axis, news.points)
      is News.Forgotten -> drop(news.key)
    }
  }


  /** One running event: which kind of event and what it is about, as its creatures are tagged. */
  data class Key(val event: String, val subjectId: Long)

  enum class Axis { FIGHTING, HOLDING, WORK }

  class Contribution(val masterId: Long, val masterName: String) {
    val points = HashMap<Axis, Double>()
    val total: Double get() = points.values.sum()
  }

  private val byEvent = HashMap<Key, MutableMap<Long, Contribution>>()

  fun add(key: Key, masterId: Long, masterName: String, axis: Axis, points: Double) {
    if (points <= 0.0) return
    restore(key, masterId, masterName, axis, points)
    news?.tell(News.Added(key, masterId, masterName, axis, points))
  }

  /** Counts points that are known already: read at boot, or made on another node. */
  @Synchronized
  fun restore(key: Key, masterId: Long, masterName: String, axis: Axis, points: Double) {
    if (points <= 0.0) return
    val contribution = byEvent.getOrPut(key) { HashMap() }.getOrPut(masterId) { Contribution(masterId, masterName) }
    contribution.points.merge(axis, points, Double::plus)
  }

  /** Each contributor's share of all that was done for the event, highest first. */
  @Synchronized
  fun sharesOf(key: Key): List<Pair<Contribution, Double>> {
    val contributions = byEvent[key]?.values.orEmpty()
    val total = contributions.sumOf { it.total }
    if (total <= 0.0) return emptyList()
    return contributions.map { it to it.total / total }.sortedByDescending { it.second }
  }

  fun forget(key: Key) {
    drop(key)
    news?.tell(News.Forgotten(key))
  }

  @Synchronized
  private fun drop(key: Key) {
    byEvent.remove(key)
  }

  /** Every contribution, for saving. */
  @Synchronized
  fun snapshot(): Map<Key, List<Contribution>> = byEvent.mapValues { (_, it) -> it.values.toList() }
}
