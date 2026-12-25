package net.bestia.zone.movement.ecs

import net.bestia.zone.ecs.core.Component

/**
 * Marks an entity whose `z` is a guess. Only the tick thread may ask where the ground is, so whoever makes up a
 * [Position] elsewhere has to invent one, and every new [Position] brings this along.
 * `ChunkStreamSystem.groundNewcomers` puts the entity on the ground and takes the marker off.
 *
 * A marker rather than "lift whatever is below the terrain", which would also lift who stands in a cave.
 */
data object Ungrounded : Component
