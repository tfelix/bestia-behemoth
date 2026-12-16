package net.bestia.zone.ecs.core

import net.bestia.zone.util.EntityId

/** Something left for the node [ownerNodeId], which simulates [entityId]. See [World.oweToOwner]. */
class Owed<T : Any>(val entityId: EntityId, val ownerNodeId: Int, val due: T)
