package net.bestia.zone.doomsday.withering

import net.bestia.zone.cluster.JobLeases
import net.bestia.zone.cluster.field.OwnGround
import net.bestia.zone.cluster.news.NewsListener
import net.bestia.zone.cluster.news.NodeNews
import net.bestia.zone.world.mana.ManaField
import org.springframework.stereotype.Component

/**
 * The corruption among several nodes, kept like the mana field: the node that directs the world lets the
 * Withering spread and saves the field. Every other node holds a copy and tells the keeper what was healed on
 * its ground.
 */
@Component
class SharedCorruption(
  private val field: CorruptionField,
  private val leases: JobLeases,
  private val ground: OwnGround,
  private val news: NodeNews,
) : NewsListener<SharedCorruption.News> {

  sealed class News {
    /** What a node changed, as change per [ManaField.Cell.key]. */
    class Changed(val cells: LongArray, val deltas: DoubleArray) : News()

    class Tile(val key: Long, val cells: FloatArray) : News()

    /** Every tile the keeper has; a copy drops the rest. */
    class Kept(val keys: LongArray) : News()
  }

  override val hears = News::class

  private var rounds = 0

  fun keepsField(): Boolean {
    return ground.isWholeWorld() || leases.holds(JobLeases.DIRECTING)
  }

  /** The keeper hands the field to the other nodes; they hand it what changed on their ground. Off the tick. */
  @Synchronized
  fun exchange() {
    if (ground.isWholeWorld()) return

    val own = field.takeOwnChanges()
    if (keepsField()) {
      // All of it now and then: a node that missed a tile, or started after it was told, has it again.
      val told = field.takeUntold(all = rounds++ % ROUNDS_BETWEEN_ALL == 0)
      told.tiles.forEach { (key, cells) -> news.tell(News.Tile(key, FloatArray(cells.size) { cells[it].toFloat() })) }
      news.tell(News.Kept(told.kept.toLongArray()))
    } else if (own.isNotEmpty()) {
      news.tell(News.Changed(own.keys.map { it.key }.toLongArray(), own.values.toDoubleArray()))
    }
  }

  override fun heard(news: News) {
    val keepsField = keepsField()
    when (news) {
      is News.Changed -> if (keepsField) field.addChanges(changesOf(news))
      is News.Tile -> if (!keepsField) field.replaceTile(news.key, DoubleArray(news.cells.size) { news.cells[it].toDouble() })
      is News.Kept -> if (!keepsField) field.keepOnly(news.keys.toSet())
    }
  }

  private fun changesOf(changed: News.Changed): Map<ManaField.Cell, Double> {
    return changed.cells.indices.associate { i ->
      ManaField.Cell((changed.cells[i] shr 32).toInt(), changed.cells[i].toInt()) to changed.deltas[i]
    }
  }

  private companion object {
    /** Five minutes at one round every thirty seconds. */
    const val ROUNDS_BETWEEN_ALL = 10
  }
}
