package net.bestia.zone.spawn.ecs

import net.bestia.zone.ecs.core.Component

/** On a creature with a den that no den counts or restocks: whoever raised it takes it out of the world again. */
data object NotRestocked : Component
