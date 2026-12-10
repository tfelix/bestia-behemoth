package net.bestia.zone.item.ecs

import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId

/**
 * A port for a feature above the item tier that keeps state per new item copy, like where a card was found.
 * [ObtainItemIntentSystem] calls it on the tick, after it put fresh copies into [holder]'s bag. A copy picked back
 * up off the ground is not fresh.
 */
fun interface FreshCopyObserver {
  fun minted(world: World, holder: EntityId, itemId: Long, instanceIds: List<Long>)
}
