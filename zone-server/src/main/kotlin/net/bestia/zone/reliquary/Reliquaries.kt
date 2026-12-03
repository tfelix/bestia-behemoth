package net.bestia.zone.reliquary

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.worldgen.core.ActorType
import net.bestia.zone.chronicle.persistence.WorldFactRepository
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.reliquary.persistence.TownReliquary
import net.bestia.zone.reliquary.persistence.TownReliquaryRepository
import net.bestia.zone.treasure.Relics
import net.bestia.zone.treasure.persistence.RelicRecordRepository
import net.bestia.zone.world.WorldService
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

/**
 * The artifacts the towns keep, as real relics in the treasury box of each temple. What lies in a box can be
 * taken out of it again, so a kept artifact is never safe for good. Off the tick.
 */
@Service
class Reliquaries(
  private val boxes: TownReliquaryRepository,
  private val inventory: InventoryService,
  private val relics: Relics,
  private val relicRecords: RelicRecordRepository,
  private val facts: WorldFactRepository,
  private val worldService: WorldService,
) {

  /**
   * Moves [relicCopy] out of [masterId]'s bag into [town]'s box. Joins the caller's transaction.
   *
   * @return false when the master does not freely hold it
   */
  @Transactional
  fun keep(masterId: Long, relicCopy: Long, town: Int): Boolean {
    val held = inventory.heldInstance(masterId, relicCopy) ?: return false
    val box = lockedBoxOf(town)
    val moved = inventory.moveToEscrow(masterId, held.item.id, relicCopy, amount = 1, escrow = box.container) != null
    boxes.save(box)

    return moved
  }

  /**
   * The history left some artifacts in the temple of a standing town. Each lies in that town's box as a relic,
   * once: an artifact that already has a copy, or that moved in play, is left alone. Boot only.
   */
  @Transactional
  fun keepWhatTheHistoryKept(towns: Set<Int>) {
    val kept = worldService.generated.world.chronicle.artifacts
      .filter { it.holder < 0 && it.keptAt in towns }
      .filter { relicRecords.findFirstByArtifact(it.index) == null }
      .filter { facts.findAllBySubjectTypeAndSubjectIndexOrderById(ActorType.ARTIFACT, it.index).isEmpty() }

    for (artifact in kept) {
      val relic = relics.unearth(artifact.index, recordNow = true) ?: continue
      val box = lockedBoxOf(artifact.keptAt)
      inventory.grantInto(box.container, relic.itemId, 1, relic.roll, relic.provenance, freshId = relic.freshId)
      boxes.save(box)
    }
    LOG.info { "Laid ${kept.size} artifacts the history kept into their temple boxes" }
  }

  private fun lockedBoxOf(town: Int): TownReliquary {
    return boxes.findByIdForUpdate(town) ?: boxes.saveAndFlush(TownReliquary(town))
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
