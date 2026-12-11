package net.bestia.zone.breeding

import net.bestia.zone.persistence.Rehydration
import net.bestia.zone.cluster.Presence
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.breeding.persistence.BestiaEggRepository
import net.bestia.zone.breeding.persistence.IncubatorRow
import net.bestia.zone.breeding.persistence.IncubatorRowRepository
import net.bestia.zone.persistence.AsyncJobExecutor
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service

/** Every Incubator's state for the tick, the same convention as [BreedingFarms]. */
@Service
class Incubators(
  private val rows: IncubatorRowRepository,
  private val eggs: BestiaEggRepository,
  private val asyncJobExecutor: AsyncJobExecutor,
) {

  private val byStructure = HashMap<Long, Incubator>()

  fun of(structureId: Long): Incubator {
    return byStructure[structureId] ?: Incubator(structureId)
  }

  fun all(): Collection<Incubator> {
    return byStructure.values
  }

  fun put(incubator: Incubator) {
    byStructure[incubator.structureId] = incubator

    val row = IncubatorRow.of(incubator)
    asyncJobExecutor.submit(incubator.structureId) { rows.save(row) }
  }

  fun remove(structureId: Long) {
    byStructure.remove(structureId) ?: return
    asyncJobExecutor.submit(structureId) { rows.deleteById(structureId) }
  }

  /** Boot-time only, before the tick starts. Rows of incubators that are no longer standing are dropped. */
  /** Forgets the record of a structure that stands on in another node's world. Its row stays, unlike after [remove]. */
  fun forget(structureId: Long) {
    byStructure.remove(structureId)
  }

  fun loadAll(structureOf: (Long) -> Presence) {
    for (row in rows.findAll()) {
      when (structureOf(row.structureId)) {
        Presence.GONE -> rows.delete(row)
        Presence.ELSEWHERE -> Unit
        Presence.HERE -> load(row)
      }
    }

    LOG.info { "Loaded ${byStructure.size} incubator(s)" }
  }

  /** The incubators of structures that were just loaded. Off the tick; the result runs on it. */
  fun read(structureIds: Collection<Long>): Rehydration {
    val incubators = rows.findAllById(structureIds).map { row -> row.toIncubator(row.eggInstanceId?.let { eggs.findByIdOrNull(it) }) }

    return Rehydration { incubators.forEach { byStructure[it.structureId] = it } }
  }

  private fun load(row: IncubatorRow) {
    val egg = row.eggInstanceId?.let { eggs.findByIdOrNull(it) }
    byStructure[row.structureId] = row.toIncubator(egg)
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
