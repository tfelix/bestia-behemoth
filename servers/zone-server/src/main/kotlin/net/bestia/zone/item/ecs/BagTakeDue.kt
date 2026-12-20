package net.bestia.zone.item.ecs

/** Units of an item that left the bag of an entity of another node. The database gave them up already. */
data class BagTakeDue(val itemId: Long, val amount: Int)
