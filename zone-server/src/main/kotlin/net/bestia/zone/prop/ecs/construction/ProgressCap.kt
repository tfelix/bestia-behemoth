package net.bestia.zone.prop.ecs.construction

import net.bestia.zone.ecs.core.Component

/** Work on this site may reach [share] of the whole, 0 to 1, until more is unlocked: a temple short of materials. */
data class ProgressCap(val share: Float) : Component
