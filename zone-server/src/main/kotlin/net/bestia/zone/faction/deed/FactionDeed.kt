package net.bestia.zone.faction.deed

import net.bestia.worldgen.core.Faction

/** A deed that serves an Order. Only a member of [faction] earns it. */
enum class FactionDeed(val faction: Faction) {
  RIFT_SEALED(Faction.ETERNITY),
}
