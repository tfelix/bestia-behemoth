package net.bestia.zone.pantheon

import net.bestia.zone.text.TextArg
import net.bestia.zone.townsfolk.knowledge.HistoryKnowledge
import org.springframework.stereotype.Component

/** The slots every line about a town's god fills: its name, its domain and its sacred species. */
@Component
class PatronTexts(
  private val patrons: TownPatrons,
) {

  fun slotsOf(patron: TownPatron): Map<String, TextArg> {
    val god = patrons.godNameOf(patron)?.let { TextArg.Name(it) } ?: TextArg.Token(HistoryKnowledge.UNKNOWN_DEITY)
    val slots = mutableMapOf(
      SLOT_GOD to god,
      SLOT_DOMAIN to TextArg.Token(DOMAIN_PREFIX + patron.domain.name),
    )
    patron.sacredSpecies?.let { slots[SLOT_SPECIES] = TextArg.Species(it) }

    return slots
  }

  companion object {
    /** The town temple's occupation in `occupations.yml`. */
    const val PRIEST = "priest"

    const val SLOT_GOD = "god"
    const val SLOT_DOMAIN = "domain"
    const val SLOT_SPECIES = "species"

    /** Followed by a `Domain` name: what the god keeps, as a phrase ("the sea", "hearth and home"). */
    const val DOMAIN_PREFIX = "DOMAIN_"
  }
}
