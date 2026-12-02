package net.bestia.zone.postal.office

import net.bestia.zone.util.EntityId

/**
 * Goods another feature takes at a post office desk, like the sealed crate of a Transport commission. The desk calls
 * every one whenever a master steps up to it. Off the tick.
 */
fun interface OfficeDeliveries {

  fun deliverAt(masterId: Long, masterEntityId: EntityId, settlement: Int)
}
