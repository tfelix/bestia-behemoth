package net.bestia.zone.reliquary.ecs

import net.bestia.zone.ecs.core.Component

/** The treasury box of [settlement]'s temple, as it stands at the temple door. */
data class Reliquary(val settlement: Int) : Component
