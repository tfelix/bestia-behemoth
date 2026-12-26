package net.bestia.zone.entity.ecs

import net.bestia.zone.ecs.core.Component

/** Stands inside the generated building with the prop id [buildingId], and goes when that building does. */
data class InsideBuilding(val buildingId: Long) : Component
