package net.bestia.zone.ai.domain.bestia

import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.util.EntityId

/** A construction site of its master's in a builder's area. Sites are always in the world, so it has an entity. */
data class OpenSite(val siteEntityId: EntityId, val structureId: Long, val position: Vec3L)
