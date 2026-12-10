package net.bestia.zone.cards

import net.bestia.zone.cards.persistence.CardAlbumRepository
import net.bestia.zone.item.container.ItemInstanceDependents
import org.springframework.stereotype.Component

/** An album destroyed on the ground takes its cards with it, like an item bundle. */
@Component
class CardAlbumInstanceDependents(
  private val albums: CardAlbumRepository,
) : ItemInstanceDependents {

  override fun deleteFor(instanceIds: Collection<Long>) {
    albums.deleteAllById(instanceIds)
  }
}
