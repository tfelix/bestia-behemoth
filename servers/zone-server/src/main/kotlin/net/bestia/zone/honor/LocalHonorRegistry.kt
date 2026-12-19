package net.bestia.zone.honor

import net.bestia.zone.cluster.news.NodeNews
import net.bestia.zone.cluster.news.NewsListener
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.ecs.core.EntityIdGenerator
import net.bestia.zone.ecs.core.SnowflakeEntityIdGenerator
import net.bestia.zone.honor.persistence.LocalHonor
import net.bestia.zone.honor.persistence.LocalHonor.Scope
import net.bestia.zone.honor.persistence.LocalHonorRepository
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.world.WorldService
import org.springframework.stereotype.Service

/**
 * Every settlement's and townsperson's honor towards every Master, kept in memory and written behind.
 *
 * Tick-thread only, like `RumourRegistry`: plain maps, loaded once at boot. Writes go to [AsyncJobExecutor] keyed
 * on the Master, so two changes to one Master's rows land in order.
 */
@Service
class LocalHonorRegistry(
  private val repository: LocalHonorRepository,
  private val asyncJobExecutor: AsyncJobExecutor,
  private val worldService: WorldService,
  private val ids: EntityIdGenerator = SnowflakeEntityIdGenerator(),
  /** Null on a node that is alone. */
  private val news: NodeNews? = null,
) : NewsListener<LocalHonorRegistry.News> {

  sealed class News {
    data class Stored(val row: LocalHonor) : News()

    data class Forgotten(val masterId: Long) : News()
  }

  override val hears = News::class


  private data class Key(val masterId: Long, val scope: Scope, val holder: Long)

  private val rows = HashMap<Key, LocalHonor>()

  val size: Int
    get() {
      return rows.size
    }

  fun ledgerOf(masterId: Long, scope: Scope, holder: Long): HonorLedger? {
    return rows[Key(masterId, scope, holder)]?.ledger
  }

  /** Every row of one scope, for the gossip sweep. */
  fun all(scope: Scope): List<LocalHonor> {
    return rows.values.filter { it.scope == scope }
  }

  /** @param untoldLoss added to what a witness has yet to tell their town; only meaningful for a grudge */
  fun store(masterId: Long, scope: Scope, holder: Long, ledger: HonorLedger, masterName: String, untoldLoss: Int = 0) {
    val row = rows.getOrPut(Key(masterId, scope, holder)) {
      LocalHonor(
        id = ids.nextId(),
        masterId = masterId,
        scope = scope,
        holder = holder,
        worldShapeVersion = worldService.record.shapeVersion,
        pipelineVersion = worldService.record.pipelineVersion,
      )
    }
    row.ledger = ledger
    row.masterName = masterName
    row.untold += untoldLoss

    save(row)
  }

  /** Every settlement and every townsperson forgets [masterId], even what they would never forget otherwise. */
  fun forget(masterId: Long) {
    if (!rows.keys.removeIf { it.masterId == masterId }) {
      return
    }

    // Keyed on the master like every save, so a save queued before cannot bring a row back.
    asyncJobExecutor.submit(masterId) { repository.deleteAllByMasterId(masterId) }
    news?.tell(News.Forgotten(masterId))
  }

  override fun heard(news: News) {
    when (news) {
      is News.Stored -> rows[Key(news.row.masterId, news.row.scope, news.row.holder)] = news.row
      is News.Forgotten -> rows.keys.removeIf { it.masterId == news.masterId }
    }
  }

  /** The witness has told their town everything they saw. */
  fun told(row: LocalHonor) {
    row.untold = 0
    save(row)
  }

  private fun save(row: LocalHonor) {
    val detached = row.copy()
    asyncJobExecutor.submit(row.masterId) { repository.save(detached) }
    news?.tell(News.Stored(detached))
  }

  /** Boot-time only. Discards rows of a different world, as `RumourRegistry.loadAll` does. */
  fun loadAll() {
    val shapeVersion = worldService.record.shapeVersion
    val pipelineVersion = worldService.record.pipelineVersion

    val (valid, orphaned) = repository.findAll().partition {
      it.worldShapeVersion == shapeVersion && it.pipelineVersion == pipelineVersion
    }

    valid.forEach { rows[Key(it.masterId, it.scope, it.holder)] = it }

    if (orphaned.isNotEmpty()) {
      repository.deleteAll(orphaned)
      LOG.warn { "${orphaned.size} local honor row(s) do not belong to this world; discarded" }
    }

    LOG.info { "Loaded $size local honor row(s)" }
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
