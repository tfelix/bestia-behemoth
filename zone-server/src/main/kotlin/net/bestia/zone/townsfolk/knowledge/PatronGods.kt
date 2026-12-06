package net.bestia.zone.townsfolk.knowledge

import net.bestia.worldgen.core.Chronicle

object PatronGods {

  /** The god a town's temple serves: its own patron, else its people's. -1 when the town knows no god. */
  fun of(chronicle: Chronicle, settlement: Int): Int {
    val town = chronicle.settlements.getOrNull(settlement) ?: return -1
    val townGod = town.patron.takeIf { it >= 0 }
    val peoplesGod = (town.ownerCiv.takeIf { it >= 0 } ?: town.foundingCiv)
      .let { chronicle.civs.getOrNull(it)?.patron }
      ?.takeIf { it >= 0 }

    return townGod ?: peoplesGod ?: -1
  }
}
