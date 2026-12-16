package net.bestia.zone.message

import net.bestia.zone.util.EntityId

/**
 * Takes a one-off event about the copy of another node's entity. Who watches that entity is known to its
 * owner only, so the event has to be told there.
 */
fun interface EventsAboutGhosts {

  fun tellOwner(ownerNodeId: Int, entityId: EntityId, msg: SMSG)
}
