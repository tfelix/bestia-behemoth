package net.bestia.zone.ai.domain.bestia

import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.util.EntityId

/** A building of its master's that lost health and may be repaired where it stands, with the entity that stands. */
data class OpenRepair(val structureId: Long, val targetEntityId: EntityId, val position: Vec3L)
