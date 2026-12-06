package net.bestia.zone.faction.deed

import net.bestia.worldgen.core.Faction

/** A deed that serves an Order. Only a member of [faction] earns it; any Order's member earns one without. */
enum class FactionDeed(val faction: Faction?) {
  RIFT_SEALED(Faction.ETERNITY),
  STORE_RAISED(Faction.ETERNITY),
  RIFT_KINDLED(Faction.CHAOS),
  /** The bonus for a kindled rift that collapsed. It goes to the Order, not to one master. */
  KINDLED_RIFT_COLLAPSED(Faction.CHAOS),
  /** Every real hour a Temper holds a rift still. */
  RIFT_TEMPERED(Faction.CIRCLE),
  /** A seal stone or a ward pillar broken by Unbind. */
  STORE_BROKEN(Faction.CHAOS),
  /** Seal the Seed ended a rift seed in a seal stone. */
  SEED_SEALED(Faction.ETERNITY),
  /** A full ward pillar emptied into crystals. */
  WARD_EMPTIED(Faction.ETERNITY),
  /** Quicken the Seed tore a rift open. */
  SEED_QUICKENED(Faction.CHAOS),
  /** Hold the Seed, and every real hour it holds a rift seed still. */
  SEED_HELD(Faction.CIRCLE),
  /** An Order finished a temple. */
  TEMPLE_BUILT(null),
  /** Every Covenant week a temple of the Order stands. */
  TEMPLE_STANDING(null),
  /** A member razed a rival Order's temple. */
  TEMPLE_RAZED(null),
  /** Every Covenant week an Order's citadel stands: a large influence in its province. */
  CITADEL_STANDING(null),
  /** A Flux Rite, Quiet Rite or Counterweight held at the Order's temple. */
  TEMPLE_RITE(null),
}
