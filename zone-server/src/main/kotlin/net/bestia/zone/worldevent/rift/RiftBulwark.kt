package net.bestia.zone.worldevent.rift

import net.bestia.zone.ecs.core.Component
import net.bestia.zone.util.EntityId

/** A gate whose seal window an Eternity Bulwark already made longer. Gone when a new window opens. */
data class RiftBulwark(val casterId: EntityId) : Component
