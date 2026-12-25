package net.bestia.zone.item.ecs

import net.bestia.zone.ecs.core.World
import net.bestia.zone.item.ecs.ObtainItemIntent.CreateItemIntent
import net.bestia.zone.item.ecs.ObtainItemIntent.CreateItemsIntent
import net.bestia.zone.util.EntityId

/**
 * Adds [grants] to what [entityId] is already due, because a second intent would replace the first. Reads the first
 * only when it writes, so two grants of one tick do not miss each other either.
 */
fun World.grantItems(entityId: EntityId, grants: List<CreateItemIntent>) {
  if (grants.isEmpty()) return

  defer {
    val due = get(entityId, CreateItemsIntent::class)?.grants.orEmpty()
    add(entityId, CreateItemsIntent(due + grants))
  }
}
