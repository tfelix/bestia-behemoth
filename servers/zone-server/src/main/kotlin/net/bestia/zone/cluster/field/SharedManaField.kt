package net.bestia.zone.cluster.field

import net.bestia.zone.cluster.JobLeases
import net.bestia.zone.cluster.news.NewsListener
import net.bestia.zone.cluster.news.NodeNews
import net.bestia.zone.world.mana.ManaField
import net.bestia.zone.world.mana.ManaFieldShare
import org.springframework.stereotype.Component

/**
 * The mana field among several nodes. Mana creeps across the whole world, so one node keeps the field: the one
 * that directs the world, which also reads it to pick events. Every other node holds a copy for its own play
 * and tells the keeper what that play added.
 */
@Component
class SharedManaField(
  private val field: ManaField,
  private val leases: JobLeases,
  private val ground: OwnGround,
  private val news: NodeNews,
) : ManaFieldShare, NewsListener<SharedManaField.News> {

  sealed class News {
    /** What play on a node changed, as change per [ManaField.Cell.key]. */
    class Added(val cells: LongArray, val deltas: DoubleArray) : News()

    /** One tile as the keeper has it. Floats: a copy needs no more, and every tile is told once a minute. */
    class Tile(val key: Long, val deltas: FloatArray) : News()

    /** Every tile the keeper has; a copy drops the rest. */
    class Kept(val keys: LongArray) : News()
  }

  override val hears = News::class

  override fun keepsField(): Boolean {
    return ground.isWholeWorld() || leases.holds(JobLeases.DIRECTING)
  }

  override fun actsAt(x: Double, y: Double): Boolean {
    return ground.has(x, y)
  }

  override fun exchange() {
    if (ground.isWholeWorld()) return

    val own = field.takeOwnChanges()
    if (keepsField()) {
      tellField()
    } else if (own.isNotEmpty()) {
      news.tell(News.Added(own.keys.map { it.key }.toLongArray(), own.values.toDoubleArray()))
    }
  }

  override fun heard(news: News) {
    val keepsField = keepsField()
    when (news) {
      is News.Added -> if (keepsField) field.addChanges(changesOf(news))
      is News.Tile -> if (!keepsField) field.replaceTile(news.key, DoubleArray(news.deltas.size) { news.deltas[it].toDouble() })
      is News.Kept -> if (!keepsField) field.keepOnly(news.keys.toSet())
    }
  }

  private fun tellField() {
    val tiles = synchronized(field) {
      field.tileKeys().mapNotNull { key ->
        field.tileArray(key)?.let { tile -> News.Tile(key, FloatArray(tile.size) { tile[it].toFloat() }) }
      }
    }
    tiles.forEach(news::tell)
    news.tell(News.Kept(tiles.map { it.key }.toLongArray()))
  }

  private fun changesOf(added: News.Added): Map<ManaField.Cell, Double> {
    return added.cells.indices.associate { i ->
      ManaField.Cell((added.cells[i] shr 32).toInt(), added.cells[i].toInt()) to added.deltas[i]
    }
  }
}
