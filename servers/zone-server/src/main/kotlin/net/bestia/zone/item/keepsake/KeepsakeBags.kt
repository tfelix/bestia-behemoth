package net.bestia.zone.item.keepsake

import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.item.bundle.ItemBundles
import net.bestia.zone.item.persistence.ItemContainer
import net.bestia.zone.item.persistence.LootSnapshot
import net.bestia.zone.ecs.core.EntityIdGenerator
import org.springframework.stereotype.Service

/** The bag of a bestia that fell under a Keepsake Ward: one warded bundle on the ground, see [KeepsakeWardEnchantment]. */
@Service
class KeepsakeBags(
  private val bundles: ItemBundles,
  private val entityIds: EntityIdGenerator,
) {

  /** Joins the caller's transaction, in which the bag gave up [contents]. Null when there is nothing to pack. */
  fun wrap(contents: List<ItemContainer.DetachedItem>, masterId: Long, at: Vec3L): LootSnapshot? {
    val bundle = bundles.pack(contents) ?: return null

    return LootSnapshot(
      entityId = entityIds.nextId(),
      itemId = ItemBundles.ITEM_ID,
      amount = 1,
      uniqueId = bundle.id,
      x = at.x, y = at.y, z = at.z,
      enchantments = listOf(KeepsakeWardEnchantment.forMaster(masterId)),
      heldWeight = bundle.heldWeight,
    )
  }
}
