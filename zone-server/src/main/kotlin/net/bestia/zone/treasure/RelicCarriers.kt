package net.bestia.zone.treasure

import net.bestia.zone.chronicle.LivingChronicle
import net.bestia.zone.chronicle.RelicHolders
import net.bestia.zone.treasure.persistence.RelicRecordRepository
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional

/** Finds a relic's copy in the bags. A copy on the ground, in storage or in the post is carried by nobody. */
@Component
class RelicCarriers(private val records: RelicRecordRepository) : RelicHolders {

  @Transactional(readOnly = true)
  override fun holderOf(artifact: Int): LivingChronicle.Doer? {
    val copy = records.findFirstByArtifact(artifact)?.itemInstanceId ?: return null
    val holder = records.masterHolding(copy) ?: records.bestiaOwnerHolding(copy) ?: return null

    return LivingChronicle.Doer(holder.masterId, holder.name)
  }
}
