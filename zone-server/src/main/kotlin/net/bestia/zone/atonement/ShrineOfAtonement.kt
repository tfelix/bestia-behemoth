package net.bestia.zone.atonement

import net.bestia.zone.ecs.core.Component

/** Marks the entity of one Shrine of Atonement. [index] is the shrine's place in the world, see `AtonementShrines`. */
data class ShrineOfAtonement(val index: Int) : Component
