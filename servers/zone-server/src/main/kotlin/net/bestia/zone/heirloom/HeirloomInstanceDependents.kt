package net.bestia.zone.heirloom

import net.bestia.zone.heirloom.persistence.HeirloomCopyRepository
import net.bestia.zone.item.container.ItemInstanceDependents
import org.springframework.stereotype.Component

/** A heirloom copy's row goes with the copy, so a master who lost theirs may pick up another. */
@Component
class HeirloomInstanceDependents(
  private val copies: HeirloomCopyRepository,
  private val items: HeirloomItems,
) : ItemInstanceDependents {

  override fun deleteFor(instanceIds: Collection<Long>) {
    copies.deleteAllById(instanceIds)
    items.forget(instanceIds)
  }
}
