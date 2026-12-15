package net.bestia.zone.quest

/** Who works a [guild objective][ObjectiveScope.GUILD] together. The guild slice above answers it. */
fun interface QuestCrews {

  /** The guild of [masterId], or null when it has none. */
  fun crewOf(masterId: Long): Long?
}
