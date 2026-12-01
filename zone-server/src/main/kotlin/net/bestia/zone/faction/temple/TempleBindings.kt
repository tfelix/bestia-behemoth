package net.bestia.zone.faction.temple

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.ecs.core.World
import net.bestia.zone.faction.persistence.TempleBindingRecord
import net.bestia.zone.faction.persistence.TempleBindingRepository
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.respawn.TempleRespawnPoints
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.WorldScopedData
import org.springframework.stereotype.Component

/**
 * Members who bound themselves to a temple at its priest get up before the priest when they fall, while the temple
 * stands and they stay in its Order. On the tick or inside a world lease only; the rows are written a moment later.
 */
@Component
class TempleBindings(
  private val repository: TempleBindingRepository,
  private val temples: TempleRegistry,
  private val jobs: AsyncJobExecutor,
) : TempleRespawnPoints, WorldScopedData {

  private val siteByMaster = HashMap<Long, Long>()

  fun restoreAll() {
    siteByMaster.clear()
    repository.findAll().associateTo(siteByMaster) { it.masterId to it.siteStructureId }
    LOG.info { "Restored ${siteByMaster.size} temple binding(s)" }
  }

  fun bind(masterId: Long, siteStructureId: Long) {
    siteByMaster[masterId] = siteStructureId
    jobs.submit(JOB_KEY) { repository.save(TempleBindingRecord(masterId, siteStructureId)) }
  }

  fun isBound(masterId: Long, siteStructureId: Long): Boolean {
    return siteByMaster[masterId] == siteStructureId
  }

  /** The temple was razed: whoever was bound there gets up at its save point again. */
  fun release(siteStructureId: Long) {
    siteByMaster.values.removeIf { it == siteStructureId }
    jobs.submit(JOB_KEY) { repository.deleteBySiteStructureId(siteStructureId) }
  }

  override fun respawnPointFor(world: World, masterEntityId: EntityId): Vec3L? {
    val masterId = world.get(masterEntityId, Master::class)?.masterId ?: return null
    val temple = siteByMaster[masterId]?.let(temples::of)?.takeIf { it.standing } ?: return null
    if (world.get(masterEntityId, FactionMembership::class)?.faction != temple.faction) {
      return null
    }

    return TempleNpc.Role.PRIEST.standingAt(temple).let { Vec3L(it.x + RETURN_OFFSET, it.y, it.z) }
  }

  /** Temples stand in one world only. */
  override fun wipe() {
    repository.deleteAllInBatch()
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
    const val JOB_KEY = "temples"

    /** In front of the priest, not on it. */
    const val RETURN_OFFSET = 2L
  }
}
