package net.bestia.zone.worldevent.rift

import net.bestia.zone.ecs.core.Component
import net.bestia.zone.util.EntityId

/** Who last lifted a spell off a rift gate, so a seal can be credited to them. */
data class RiftSealer(val casterId: EntityId) : Component
