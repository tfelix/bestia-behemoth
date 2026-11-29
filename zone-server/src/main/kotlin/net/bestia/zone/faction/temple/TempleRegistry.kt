package net.bestia.zone.faction.temple

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.faction.persistence.TempleRecord
import net.bestia.zone.faction.persistence.TempleRecordRepository
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.stronghold.TrackProgress
import net.bestia.zone.world.WorldScopedData
import org.springframework.stereotype.Component

/** Every Order's temples, in memory. Tick thread only after [restoreAll]; the rows are written a moment later. */
@Component
class TempleRegistry(
  private val repository: TempleRecordRepository,
  private val jobs: AsyncJobExecutor,
) : WorldScopedData {

  private val bySite = HashMap<Long, Temple>()

  fun restoreAll() {
    bySite.clear()
    repository.findAll().associateTo(bySite) { it.siteStructureId to templeOf(it) }
    LOG.info { "Restored ${bySite.size} temple(s)" }
  }

  fun all(): Collection<Temple> {
    return bySite.values
  }

  fun of(siteStructureId: Long): Temple? {
    return bySite[siteStructureId]
  }

  fun put(temple: Temple) {
    bySite[temple.siteStructureId] = temple
    val row = TempleRecord(
      temple.siteStructureId, temple.faction, temple.provinceIndex, temple.at.x, temple.at.y, temple.at.z,
      temple.placedByMasterId, temple.placedAt, temple.siteWorkedAt, temple.phasesDelivered, temple.questId, temple.standing,
      temple.hp, temple.defense.level, temple.defense.steps,
    )
    jobs.submit(JOB_KEY) { repository.save(row) }
  }

  fun remove(temple: Temple) {
    bySite.remove(temple.siteStructureId)
    jobs.submit(JOB_KEY) { repository.deleteById(temple.siteStructureId) }
  }

  /** Temples stand in one world only. */
  override fun wipe() {
    repository.deleteAllInBatch()
  }

  private fun templeOf(row: TempleRecord): Temple {
    return Temple(
      row.siteStructureId, row.faction, row.provinceIndex, Vec3L(row.x, row.y, row.z), row.placedByMasterId,
      row.placedAt, row.siteWorkedAt, row.phasesDelivered, row.questId, row.standing,
      row.hp, TrackProgress(row.defenseLevel, row.defenseSteps),
    )
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
    const val JOB_KEY = "temples"
  }
}
