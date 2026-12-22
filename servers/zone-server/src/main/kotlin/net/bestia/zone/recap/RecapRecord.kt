package net.bestia.zone.recap

import net.bestia.zone.gamelog.Tally

/**
 * Who did the most of something in a world.
 *
 * @param shameful nothing to be proud of: only the master itself reads it in the recap
 */
enum class RecapRecord(
  val tally: Tally,
  val measure: Measure,
  val subject: SubjectKind = SubjectKind.NONE,
  val shameful: Boolean = false,
) {
  MOST_KILLS(Tally.KILLS, Measure.SUM),
  MOST_KILLS_OF_SPECIES(Tally.KILLS, Measure.HIGHEST, SubjectKind.SPECIES),
  MOST_DEATHS(Tally.DEATHS, Measure.SUM, shameful = true),
  NEMESIS(Tally.DEATHS, Measure.HIGHEST, SubjectKind.SPECIES, shameful = true),
  MOST_PLAYER_KILLS(Tally.PLAYER_KILLS, Measure.SUM),
  MOST_OUTLAWS_KILLED(Tally.OUTLAWS_KILLED, Measure.SUM),
  HIGHEST_LEVEL(Tally.LEVEL, Measure.HIGHEST),
  FURTHEST_WALKED(Tally.METRES_WALKED, Measure.SUM),
  MOST_GROUND_CHARTED(Tally.SQUARE_METRES_CHARTED, Measure.SUM),
  MOST_FACTS_LEARNED(Tally.FACTS_LEARNED, Measure.SUM),
  MOST_CACHES_DUG(Tally.CACHES_DUG, Measure.SUM),
  MOST_BUILDINGS(Tally.BUILDINGS, Measure.SUM),
  MOST_TOWNS_HELPED(Tally.TOWN_COINS, Measure.DIFFERENT),
  MOST_SPECIES_CAUGHT(Tally.CAUGHT, Measure.DIFFERENT),
  GREATEST_LOSS(Tally.BESTIA_LOST, Measure.HIGHEST, SubjectKind.SPECIES, shameful = true),
  RAREST_DROP(Tally.RARE_DROP, Measure.HIGHEST, SubjectKind.ITEM),
  HIGHEST_UPGRADE(Tally.UPGRADE, Measure.HIGHEST, SubjectKind.ITEM),
  MOST_CRAFTED(Tally.CRAFTED, Measure.SUM),
  MOST_FAMOUS_CRAFTER(Tally.WORKS_HELD_BY, Measure.DIFFERENT),
  MOST_PARCELS(Tally.PARCELS, Measure.SUM),
  MOST_CARD_WINS(Tally.CARD_WINS, Measure.SUM),
  MOST_RIFTS_SEALED(Tally.RIFTS_SEALED, Measure.SUM),
  MOST_RIFTS_KINDLED(Tally.RIFTS_KINDLED, Measure.SUM),
  MOST_HONOR(Tally.HONOR, Measure.HIGHEST),
  MOST_INFAMY(Tally.INFAMY, Measure.HIGHEST, shameful = true),
  MOST_THEFTS(Tally.THEFTS, Measure.SUM, shameful = true),
  HIGHEST_GUILD_LEVEL(Tally.GUILD_LEVEL, Measure.HIGHEST),
  MOST_STRONGHOLDS_TAKEN(Tally.STRONGHOLDS_TAKEN, Measure.SUM);

  /** How an owner's tally rows, one for each subject, become its one number. */
  enum class Measure { SUM, HIGHEST, DIFFERENT }
}
