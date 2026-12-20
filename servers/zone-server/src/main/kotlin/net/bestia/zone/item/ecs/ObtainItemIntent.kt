package net.bestia.zone.item.ecs

import net.bestia.zone.ecs.codec.NotMirrored
import net.bestia.zone.item.ItemProvenance
import net.bestia.zone.item.stat.ItemRoll
import net.bestia.zone.ecs.core.Component
import net.bestia.zone.util.EntityId

/**
 * Describes the intent to add an item to the inventory component of an entity. Rather than every
 * caller (message handlers, chat commands, scripts, ...) duplicating the "check capacity, add to
 * inventory, persist" logic, they just attach one of these to the entity that should receive the
 * item; [ObtainItemIntentSystem] resolves it (and may reject it) on the next tick.
 *
 * This is grouped as a sealed class purely for documentation/exhaustiveness at call sites - the
 * ECS itself has no notion of it. [net.bestia.zone.ecs.core.World] stores and queries components
 * keyed by their concrete runtime type, never a declared base type, so [ObtainItemIntentSystem]
 * queries each subtype ([LootItemIntent], [CreateItemIntent], [CreateItemsIntent]) separately rather than querying
 * `ObtainItemIntent::class` (which would never match anything).
 */
sealed class ObtainItemIntent : Component {
  /**
   * Attempt to pick up the item stack visualized by the ground entity [sourceEntityItemStackId].
   * Loots the whole stack atomically - there is no partial-amount loot.
   */
  class LootItemIntent(
    val sourceEntityItemStackId: EntityId,
  ) : ObtainItemIntent()

  /**
   * Creates [amount] of item [itemId] out of thin air (no source entity/stack involved) - e.g. the
   * `/item` GM command, a quest reward or a forge. A forged copy brings its [roll] and its [provenance].
   *
   * [freshId] names the one new copy up front, from `PlayerItemIds`, for a caller that keeps a row about it. A
   * copy dropped at the feet for want of room gets a new id when it is picked up.
   */
  @NotMirrored("An intent is for the node that simulates the entity; OwedItems carries one made elsewhere")
  class CreateItemIntent(
    val itemId: Long,
    val amount: Int,
    val roll: ItemRoll? = null,
    val provenance: ItemProvenance? = null,
    val freshId: Long = 0L,
  ) : ObtainItemIntent()

  /**
   * Several [CreateItemIntent]s for one entity at once. One [CreateItemIntent] fits on an entity at a time,
   * so a payer of several goods appends to this instead, and nothing it adds overwrites another grant.
   */
  @NotMirrored("An intent is for the node that simulates the entity; OwedItems carries one made elsewhere")
  class CreateItemsIntent(val grants: List<CreateItemIntent>) : ObtainItemIntent()
}
