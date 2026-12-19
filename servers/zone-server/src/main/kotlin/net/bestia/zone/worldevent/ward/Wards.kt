package net.bestia.zone.worldevent.ward

import net.bestia.zone.cluster.news.NewsListener
import net.bestia.zone.cluster.news.NodeNews
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.worldgen.core.ChunkPos
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.prop.PropKindRegistry
import net.bestia.zone.prop.WorldObjectSite
import net.bestia.zone.prop.WorldObjectSource
import net.bestia.zone.world.WorldService
import net.bestia.zone.worldevent.persistence.StoredWard
import net.bestia.zone.worldevent.persistence.StoredWardRepository
import org.springframework.stereotype.Component

/**
 * The ward pillars Eternity raised, served per chunk like the seal stones. A ward is inserted at once so it has its
 * id, and written as a detached copy afterwards, so a write off the tick never reads a charge the tick is changing.
 * Tick-thread only, loaded at boot.
 */
@Component
class Wards(
  private val repository: StoredWardRepository,
  private val propKinds: PropKindRegistry,
  private val worldService: WorldService,
  private val asyncJobExecutor: AsyncJobExecutor,
  private val news: NodeNews? = null,
) : WorldObjectSource, NewsListener<Wards.News> {

  /** @property removedIds wards taken down; [saved] holds wards raised or changed */
  class News(val saved: List<StoredWard>, val removedIds: List<Long>)

  override val hears = News::class

  override fun heard(news: News) {
    val changed = news.saved.mapTo(HashSet()) { it.id } + news.removedIds
    wards.removeIf { it.id in changed }
    wards += news.saved
  }


  private val wards = ArrayList<StoredWard>()

  override val kinds: Set<StaticEntityKind> = setOf(StaticEntityKind.WARD_PILLAR)

  override fun sitesIn(chunk: ChunkPos): List<WorldObjectSite> {
    val size = worldService.config.chunkSize.toLong()
    return wards
      .filter { Math.floorDiv(it.x, size).toInt() == chunk.x && Math.floorDiv(it.y, size).toInt() == chunk.y }
      .map(::siteOf)
  }

  fun all(): List<StoredWard> {
    return wards.toList()
  }

  /** Raises an empty ward of [ownerMasterId] at [at], holding up to [capacityMotes]. */
  fun raise(at: Vec3L, ownerMasterId: Long, capacityMotes: Double): StoredWard {
    val ward = repository.save(
      StoredWard(
        x = at.x, y = at.y, z = at.z, ownerMasterId = ownerMasterId, capacityMotes = capacityMotes,
        worldShapeVersion = worldService.record.shapeVersion, pipelineVersion = worldService.record.pipelineVersion,
      )
    )
    wards += ward
    news?.tell(News(listOf(copyOf(ward)), emptyList()))
    return ward
  }

  fun siteOf(ward: StoredWard): WorldObjectSite {
    return WorldObjectSite(
      kind = StaticEntityKind.WARD_PILLAR,
      propId = 0,
      position = Vec3L(ward.x, ward.y, ward.z),
      variant = 0,
      heightDm = (propKinds.of(StaticEntityKind.WARD_PILLAR).collider.height * 10).toInt(),
      yaw = 0f,
    )
  }

  /** Writes [changed] off the tick. */
  fun saveAll(changed: Collection<StoredWard>) {
    val rows = changed.map(::copyOf)
    if (rows.isEmpty()) return
    asyncJobExecutor.submit(JOB_KEY) { repository.saveAll(rows) }
    news?.tell(News(changed.map(::copyOf), emptyList()))
  }

  /** Takes the ward away and deletes it off the tick. Its standing pillar is the caller's to remove. */
  fun remove(ward: StoredWard) {
    wards -= ward
    val id = ward.id
    news?.tell(News(emptyList(), listOf(id)))
    asyncJobExecutor.submit(JOB_KEY) { repository.deleteById(id) }
  }

  /** Boot only. Deletes the wards of another world. */
  fun loadAll() {
    val (current, stale) = repository.findAll().partition {
      it.worldShapeVersion == worldService.record.shapeVersion && it.pipelineVersion == worldService.record.pipelineVersion
    }
    if (stale.isNotEmpty()) repository.deleteAll(stale)
    wards += current
    LOG.info { "Loaded ${wards.size} ward pillar(s)" }
  }

  private fun copyOf(ward: StoredWard): StoredWard {
    return StoredWard(
      ward.x, ward.y, ward.z, ward.ownerMasterId, ward.chargeMotes, ward.capacityMotes, ward.fullSinceSecond,
      ward.worldShapeVersion, ward.pipelineVersion,
    ).also { it.id = ward.id }
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
    const val JOB_KEY = "wards"
  }
}
