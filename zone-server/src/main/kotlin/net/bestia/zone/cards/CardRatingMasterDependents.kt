package net.bestia.zone.cards

import net.bestia.zone.cards.persistence.CardRatingRepository
import net.bestia.zone.master.MasterDependents
import org.springframework.stereotype.Component

@Component
class CardRatingMasterDependents(private val ratings: CardRatingRepository) : MasterDependents {

  override fun deleteFor(masterId: Long) {
    ratings.deleteById(masterId)
  }
}
