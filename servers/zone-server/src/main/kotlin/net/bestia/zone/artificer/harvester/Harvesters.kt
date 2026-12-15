package net.bestia.zone.artificer.harvester

import net.bestia.zone.persistence.Rehydration
import net.bestia.zone.cluster.Presence
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.artificer.persistence.HarvesterRow
import net.bestia.zone.artificer.persistence.HarvesterRowRepository
import net.bestia.zone.persistence.AsyncJobExecutor
import org.springframework.stereotype.Service

/** Every Mana Harvester's state for the tick, written through to its row off it, as `Incubators` does. */
@Service
class Harvesters(
  private val rows: HarvesterRowRepository,
  private val asyncJobExecutor: AsyncJobExecutor,
) {

  private val byStructure = HashMap<Long, Harvester>()

  fun of(structureId: Long): Harvester = byStructure[structureId] ?: Harvester(structureId)

  fun all(): Collection<Harvester> = byStructure.values

  fun put(harvester: Harvester) {
    byStructure[harvester.structureId] = harvester

    val row = HarvesterRow.of(harvester)
    asyncJobExecutor.submit(harvester.structureId) { rows.save(row) }
  }

  fun remove(structureId: Long) {
    byStructure.remove(structureId) ?: return
    asyncJobExecutor.submit(structureId) { rows.deleteById(structureId) }
  }

  /** Boot-time only, before the tick starts. Rows of harvesters no longer standing are dropped. */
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

    LOG.info { "Loaded ${byStructure.size} mana harvester(s)" }
  }

  /** The harvesters of structures that were just loaded. Off the tick; the result runs on it. */
  fun read(structureIds: Collection<Long>): Rehydration {
    val harvesters = rows.findAllById(structureIds).map { it.toHarvester() }

    return Rehydration { harvesters.forEach { byStructure[it.structureId] = it } }
  }

  private fun load(row: HarvesterRow) {
    byStructure[row.structureId] = row.toHarvester()
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
