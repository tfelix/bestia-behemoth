package net.bestia.zone.identity.ecs

import net.bestia.worldgen.core.Faction
import net.bestia.zone.ecs.core.Component

/** Belongs to an Order as a whole, such as a temple. Its members cannot harm it, and only they may build on it. */
data class FactionOwned(
  val faction: Faction,
) : Component
