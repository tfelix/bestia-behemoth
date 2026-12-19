package net.bestia.zone.treasure

import net.bestia.zone.cluster.news.NodeNews
import net.bestia.zone.cluster.news.NewsListener
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.bus.contract.MapShape
import net.bestia.zone.treasure.persistence.TreasureMapRecord
import net.bestia.zone.treasure.persistence.TreasureMapRecordRepository
import org.springframework.stereotype.Service
import java.util.concurrent.ConcurrentHashMap

/**
 * Every treasure map copy that still points at a buried cache, in memory. Read on the tick for the map markers,
 * written by the job that draws a map, so it is a concurrent map.
 */
@Service
class TreasureMapRegistry(
  private val repository: TreasureMapRecordRepository,
  /** Null on a node that is alone. */
  private val news: NodeNews? = null,
) : NewsListener<TreasureMapRegistry.News> {

  sealed class News {
    data class Drawn(val record: TreasureMapRecord) : News()

    data class Forgotten(val copies: List<Long>) : News()
  }

  override val hears = News::class

  override fun heard(news: News) {
    when (news) {
      is News.Drawn -> byCopy[news.record.itemInstanceId] = news.record
      is News.Forgotten -> news.copies.forEach(byCopy::remove)
    }
  }


  private val byCopy = ConcurrentHashMap<Long, TreasureMapRecord>()

  fun restoreAll() {
    byCopy.clear()
    repository.findAll().associateByTo(byCopy) { it.itemInstanceId }
    LOG.info { "Restored ${byCopy.size} treasure maps" }
  }

  /** The search area the copy [uniqueId] draws on its holder's map, in metres. */
  fun circleOf(uniqueId: Long): MapShape.Circle? {
    val record = byCopy[uniqueId] ?: return null
    return MapShape.Circle(record.centreX, record.centreY, record.radius)
  }

  fun put(record: TreasureMapRecord) {
    byCopy[record.itemInstanceId] = record
    news?.tell(News.Drawn(record))
  }

  /** Forgets every copy that points at the cache, and answers which they were. */
  fun takeAllOf(cacheId: Long): List<Long> {
    val copies = byCopy.values.filter { it.cacheId == cacheId }.map { it.itemInstanceId }
    forget(copies)
    return copies
  }

  fun forget(copies: Collection<Long>) {
    val known = copies.filter { byCopy.remove(it) != null }
    if (known.isNotEmpty()) news?.tell(News.Forgotten(known))
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
