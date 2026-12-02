package net.bestia.zone.blackboard

import net.bestia.zone.ecs.core.World
import net.bestia.zone.item.ecs.Equipment
import net.bestia.zone.item.ecs.Inventory
import net.bestia.zone.util.EntityId

/** What a master may give up at a board: loose copies of [itemId], not gear being worn. */
fun looseCopiesOf(world: World, masterEntityId: EntityId, itemId: Long): List<Inventory.Item> {
  val worn = world.get(masterEntityId, Equipment::class)
  val held = world.get(masterEntityId, Inventory::class)?.getItems() ?: return emptyList()

  return held.filter { it.itemId == itemId && !it.equipped && worn?.isWorn(it.uniqueId) != true }
}
