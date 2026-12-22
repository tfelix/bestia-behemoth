package net.bestia.zone.item.container

import net.bestia.zone.BestiaEvent

/**
 * Single copies of the items [itemIds] came into or left a bag of a master. Published in the transaction of the move,
 * so what hangs on a copy, such as a chart's map, can follow it whichever way it changed hands.
 */
class ItemCopiesMovedEvent(source: Any, val masterId: Long, val itemIds: Set<Long>) : BestiaEvent(source)
