package net.bestia.zone.recap

import net.bestia.zone.gamelog.Highlight
import net.bestia.zone.gamelog.persistence.GameLogReader.HighlightRow

/** Picks what of a world's many firsts is worth telling: of a hundred first kills, the last few were the hard ones. */
object RecapHeadlines {

  fun of(rows: List<HighlightRow>): List<HighlightRow> {
    return rows.groupBy { it.highlight }.flatMap { (highlight, all) -> pick(highlight, all) }
  }

  /** [all] is ordered by the day it happened. */
  private fun pick(highlight: Highlight, all: List<HighlightRow>): List<HighlightRow> {
    return when (highlight) {
      Highlight.WORLD_BOSS_SLAIN, Highlight.WORLD_BOSS_CAUGHT, Highlight.TOWN_GREW, Highlight.TEMPLE_BUILT,
      Highlight.CITADEL_BUILT, Highlight.GOD_REMEMBERED, Highlight.HOUSE_CLAIMED -> all
      Highlight.LEVEL_REACHED -> all.sortedByDescending { it.subject.toIntOrNull() ?: 0 }.take(1)
      Highlight.PROFESSION_LEVEL_REACHED ->
        all.sortedByDescending { it.subject.substringAfter('/').toIntOrNull() ?: 0 }.take(SEVERAL)
      Highlight.SPECIES_SLAIN, Highlight.SPECIES_CAUGHT, Highlight.RECIPE_DISCOVERED -> all.takeLast(SEVERAL)
      Highlight.SKILL_MASTERED, Highlight.BUILDING_RAISED, Highlight.RELIC_FOUND, Highlight.EMPYRITE_SEED_FOUND,
      Highlight.PROVINCE_CHARTED -> all.take(SEVERAL)
      else -> all.take(1)
    }
  }

  private const val SEVERAL = 3
}
