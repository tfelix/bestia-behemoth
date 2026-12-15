package net.bestia.zone.cards.match

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.cards.CardsConfig
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.material.ItemMaterial
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.test.assertContains

/** Needs the table module, like [CardTableTest]. */
class CardItemValidatorTest {

  private val loader = CardTableLoader(CardsConfig())
  private lateinit var rulesCards: List<Int>

  @BeforeEach
  fun loadModule() {
    assumeTrue(loader.table != null || System.getenv("CI") != null, "run bestiarium/crates/table/build.sh first")
    rulesCards = loader.table!!.rules().cardIds
  }

  @Test
  fun `one item per card passes`() {
    validatorOver(rulesCards.map { card -> cardItem(itemId = 1_000L + card, card) }).validate()
  }

  @Test
  fun `a card without an item, a card with two and an item of no card each fail`() {
    val items = rulesCards.drop(1).map { card -> cardItem(itemId = 1_000L + card, card) } +
      cardItem(itemId = 1L, rulesCards.last()) +
      cardItem(itemId = 2L, card = 99_999)

    val failure = assertThrows<IllegalStateException> { validatorOver(items).validate() }

    assertContains(failure.message!!, "without an item: [${rulesCards.first()}]")
    assertContains(failure.message!!, "more than one item: {${rulesCards.last()}=")
    assertContains(failure.message!!, "does not deal: {99999=[2]}")
  }

  @Test
  fun `without the module there is nothing to check`() {
    val itemOfNoCard = cardItem(itemId = 2L, card = 99_999)
    val registry = mockk<ItemTemplateRegistry> { every { all() } returns listOf(itemOfNoCard) }

    CardItemValidator(CardTableLoader(CardsConfig(matchesEnabled = false)), registry).validate()
  }

  private fun validatorOver(items: List<ItemTemplateRegistry.Template>): CardItemValidator {
    val apple = ItemTemplateRegistry.Template(3L, 1, 15, true, 0, ItemMaterial.FOOD)
    val registry = mockk<ItemTemplateRegistry> { every { all() } returns items + apple }
    return CardItemValidator(loader, registry)
  }

  private fun cardItem(itemId: Long, card: Int): ItemTemplateRegistry.Template {
    return ItemTemplateRegistry.Template(
      id = itemId, baseLevel = 1, weight = 1, stackable = false, maxDurability = 0, material = ItemMaterial.PAPER,
      cardRulesId = card,
    )
  }
}
