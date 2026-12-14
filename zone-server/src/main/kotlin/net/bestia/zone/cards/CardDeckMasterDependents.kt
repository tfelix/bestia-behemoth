package net.bestia.zone.cards

import net.bestia.zone.cards.persistence.CardDeckRepository
import net.bestia.zone.master.MasterDependents
import org.springframework.stereotype.Component

@Component
class CardDeckMasterDependents(private val decks: CardDeckRepository) : MasterDependents {

  override fun deleteFor(masterId: Long) {
    decks.deleteAllByMasterId(masterId)
  }
}
