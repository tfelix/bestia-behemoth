package net.bestia.zone.pantheon

import net.bestia.zone.text.TextArg
import net.bestia.zone.townsfolk.knowledge.HistoryKnowledge
import org.springframework.stereotype.Component

/** The slots every line about a town's god fills: its name, its domain, its day of the week and its sacred species. */
@Component
class PatronTexts(
  private val patrons: TownPatrons,
  private val calendar: FeastCalendar,
) {

  fun slotsOf(patron: TownPatron): Map<String, TextArg> {
    val god = patrons.godNameOf(patron)?.let { TextArg.Name(it) } ?: TextArg.Token(HistoryKnowledge.UNKNOWN_DEITY)
    val slots = mutableMapOf(
      SLOT_GOD to god,
      SLOT_DOMAIN to TextArg.Token(DOMAIN_PREFIX + patron.domain.name),
    )
    calendar.godsDayOf(patron.settlement)?.let { slots[SLOT_WEEKDAY] = TextArg.Token(WEEKDAY_PREFIX + it) }
    patron.sacredSpecies?.let { slots[SLOT_SPECIES] = TextArg.Species(it) }

    return slots
  }

  companion object {
    /** The town temple's occupation in `occupations.yml`. */
    const val PRIEST = "priest"

    const val SLOT_GOD = "god"
    const val SLOT_DOMAIN = "domain"
    const val SLOT_WEEKDAY = "weekday"
    const val SLOT_SPECIES = "species"

    /** Followed by a `Domain` name: what the god keeps, as a phrase ("the sea", "hearth and home"). */
    const val DOMAIN_PREFIX = "DOMAIN_"

    /** Followed by the day of the Bestia week, from 0: its name, as the client clock shows it. */
    const val WEEKDAY_PREFIX = "WEEKDAY_"
  }
}
