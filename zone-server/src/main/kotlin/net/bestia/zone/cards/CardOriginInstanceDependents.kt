package net.bestia.zone.cards

import net.bestia.zone.cards.persistence.CardOriginRepository
import net.bestia.zone.item.container.ItemInstanceDependents
import org.springframework.stereotype.Component

/** A card's origin goes with the card. */
@Component
class CardOriginInstanceDependents(
  private val origins: CardOriginRepository,
  private val cardOrigins: CardOrigins,
) : ItemInstanceDependents {

  override fun deleteFor(instanceIds: Collection<Long>) {
    origins.deleteAllById(instanceIds)
    cardOrigins.forget(instanceIds)
  }
}
