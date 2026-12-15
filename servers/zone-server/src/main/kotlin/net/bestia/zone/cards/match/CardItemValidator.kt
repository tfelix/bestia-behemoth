package net.bestia.zone.cards.match

import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.util.CatalogValidator
import org.springframework.stereotype.Component

/**
 * Checks that each card the table deals has exactly one card item, and that each card item names a card the table
 * deals. A master can only build a deck from cards held as items, so a card without an item could never be played,
 * and an item without a card would break the match it is played in.
 *
 * Without the table module card matches are off and there is nothing to check against.
 */
@Component
class CardItemValidator(
  private val loader: CardTableLoader,
  private val items: ItemTemplateRegistry,
) : CatalogValidator {

  override fun validate() {
    val table = loader.table ?: return
    val rulesCards = table.rules().cardIds.toSet()
    val itemsByCard = items.all().filter { it.isCard }.groupBy { it.cardRulesId!! }

    val withoutItem = rulesCards.filter { it !in itemsByCard }
    val withTwoItems = itemsByCard.filterValues { it.size > 1 }.mapValues { (_, cards) -> cards.map { it.id } }
    val notDealt = itemsByCard.filterKeys { it !in rulesCards }.mapValues { (_, cards) -> cards.map { it.id } }

    check(withoutItem.isEmpty() && withTwoItems.isEmpty() && notDealt.isEmpty()) {
      "Card items and the card table disagree. Rules cards without an item: $withoutItem. Rules cards with " +
        "more than one item: $withTwoItems. Items of cards the table does not deal: $notDealt. If items.yml is " +
        "right, rebuild the module with bestiarium/crates/table/build.sh."
    }
  }
}
