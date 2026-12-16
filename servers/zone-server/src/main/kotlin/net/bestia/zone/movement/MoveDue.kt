package net.bestia.zone.movement

import net.bestia.zone.geometry.Vec3L

/** A push, a pull or a blink for an entity of another node, as [ForcedMovement] was asked for it. */
data class MoveDue(val to: Vec3L, val maxTiles: Int, val keepDistance: Int, val isBlink: Boolean)
