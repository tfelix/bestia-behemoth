package net.bestia.zone.cards.pack

import net.bestia.zone.cards.match.CardTableLoader
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.persistence.CardRarity
import net.bestia.zone.item.persistence.Item
import net.bestia.zone.util.CatalogValidator
import org.springframework.stereotype.Component

/**
 * Checks `card_packs.yml` against the items and the rules: a pack that names a card without an item, or a starter
 * the rules refuse, would only fail when a player opens it.
 */
@Component
class CardPackValidator(
  private val packs: CardPacks,
  private val items: ItemTemplateRegistry,
  private val loader: CardTableLoader,
) : CatalogValidator {

  override fun validate() {
    val packItems = listOf(packs.booster.itemId) + packs.starters.map { it.itemId }
    val notUsable = packItems.filter { items.templateOf(it)?.type != Item.ItemType.USABLE }
    check(notUsable.isEmpty()) { "Card packs must be USABLE items to be opened: $notUsable" }

    val emptyPools = packs.pools.filterValues { it.isEmpty() }.keys
    check(emptyPools.isEmpty() && packs.ultraRares.isNotEmpty()) {
      "The First Hunt booster draws from an empty pool: $emptyPools, ${packs.ultraRares.size} Ultra Rare cards"
    }

    val wellsprings = packs.pools.getValue(CardPacks.Pool.WELLSPRING)
    val oddWellsprings = wellsprings.filter { card ->
      val template = packs.itemIdOf(card)?.let { items.templateOf(it) }
      template == null || template.cardRarity != CardRarity.COMMON || template.cardSpecies != null
    }
    check(oddWellsprings.isEmpty()) { "Booster Wellsprings must be Common booster cards: $oddWellsprings" }

    packs.starters.forEach { starter ->
      val unknown = starter.cards.keys.filter { packs.itemIdOf(it) == null }
      check(unknown.isEmpty()) { "Starter '${starter.deckName}' names cards without an item: $unknown" }

      val problems = loader.table?.deckProblems(starter.cards.flatMap { (card, copies) -> List(copies) { card } })
      check(problems.isNullOrEmpty()) { "The rules refuse starter '${starter.deckName}': $problems" }
    }
  }
}
