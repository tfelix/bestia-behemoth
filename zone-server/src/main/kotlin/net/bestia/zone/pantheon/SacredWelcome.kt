package net.bestia.zone.pantheon

import net.bestia.zone.ecs.core.Component

/** A master who came into [settlement] with its sacred beast at their side, which the town's shops honour. */
data class SacredWelcome(val settlement: Int) : Component
