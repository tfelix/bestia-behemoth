package net.bestia.zone.worldboss.agenda

/** Tells the towns about the raids of a world boss. A higher slice keeps the rumours. From any thread. */
interface WorldBossNews {

  /** A boss has left its lair for [settlement]. */
  fun marchesOn(settlement: Int)

  /** It wrecked what it wanted in [settlement] and went home. */
  fun raided(settlement: Int)

  /** Players drove it off before that, or killed it. */
  fun drivenOff(settlement: Int)
}
