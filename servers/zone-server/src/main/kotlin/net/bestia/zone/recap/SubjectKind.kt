package net.bestia.zone.recap

import net.bestia.zone.gamelog.Highlight

/** What the stored subject of a tally or highlight names. */
enum class SubjectKind {
  NONE,
  SPECIES,
  ITEM,
  RECIPE,

  /** Sent as it is stored. */
  PLAIN;

  companion object {
    fun of(highlight: Highlight): SubjectKind {
      return when (highlight) {
        Highlight.WORLD_BOSS_SLAIN, Highlight.WORLD_BOSS_CAUGHT, Highlight.SPECIES_SLAIN, Highlight.SPECIES_CAUGHT,
        Highlight.BESTIA_BRED, Highlight.PERFECT_BESTIA -> SPECIES
        Highlight.RECIPE_DISCOVERED -> RECIPE
        Highlight.LEVEL_REACHED, Highlight.PROFESSION_LEVEL_REACHED, Highlight.SKILL_MASTERED, Highlight.BUILDING_RAISED,
        Highlight.TOWN_GREW, Highlight.TEMPLE_BUILT, Highlight.CITADEL_BUILT -> PLAIN
        else -> NONE
      }
    }
  }
}
