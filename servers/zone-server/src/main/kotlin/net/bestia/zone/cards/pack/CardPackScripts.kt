package net.bestia.zone.cards.pack

import net.bestia.zone.cards.CardDecks
import net.bestia.zone.item.script.ItemScript
import net.bestia.zone.item.script.ItemScriptSource
import net.bestia.zone.persistence.AsyncJobExecutor
import org.springframework.stereotype.Component

/** The scripts of the packs in [CardPacks]: one for the booster and one per starter deck. */
@Component
class CardPackScripts(
  private val packs: CardPacks,
  private val opening: CardPackOpening,
  private val decks: CardDecks,
  private val asyncJobExecutor: AsyncJobExecutor,
) : ItemScriptSource {

  override fun scripts(): List<ItemScript> {
    val starters = packs.starters.map { StarterDeckScript(it, opening, decks, asyncJobExecutor) }

    return listOf(CardBoosterScript(packs, opening)) + starters
  }
}
