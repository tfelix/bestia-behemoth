package net.bestia.zone.cards.pack

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.material.ItemMaterial
import net.bestia.zone.item.persistence.CardRarity
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.core.io.ClassPathResource
import java.util.Random
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CardPacksTest {

  private val templates = listOf(
    (1..6).map { card(it, CardRarity.COMMON) },
    listOf(card(7, CardRarity.COMMON), card(8, CardRarity.COMMON), card(9, CardRarity.UNCOMMON)),
    listOf(card(10, CardRarity.RARE), card(11, CardRarity.ULTRA_RARE)),
    listOf(card(12, CardRarity.RARE, species = "blob"), card(13, CardRarity.ULTRA_RARE, species = "dragon")),
  ).flatten()

  private val items = mockk<ItemTemplateRegistry> {
    every { all() } returns templates
    every { idOf("first_hunt_booster") } returns BOOSTER
  }

  private val packs = CardPacks(items)

  @BeforeEach
  fun loadTheRealFile() {
    ClassPathResource("card_packs.yml").inputStream.use { packs.loadFrom(it) }
  }

  @Test
  fun `a booster holds a Wellspring, ten Commons, three Uncommons and a Rare, and never a species card`() {
    val cards = packs.drawBooster(FixedChance(0.5))

    assertEquals(15, cards.size)
    assertTrue(cards[0] in 1..6)
    assertTrue(cards.subList(1, 11).all { it in 7..8 })
    assertEquals(listOf(9, 9, 9), cards.subList(11, 14))
    assertEquals(10, cards.last())
  }

  @Test
  fun `in one booster of eight the Rare card is Ultra Rare`() {
    assertEquals(11, packs.drawBooster(FixedChance(0.1)).last())
    assertEquals(10, packs.drawBooster(FixedChance(0.125)).last())
  }

  @Test
  fun `the starter decks hold sixty cards each`() {
    every { items.idOf(any()) } returns STARTER

    packs.starters.forEach { assertEquals(60, it.cards.values.sum(), it.deckName) }
    assertEquals(6, packs.starters.size)
  }

  private fun card(rulesId: Int, rarity: CardRarity, species: String? = null) =
    ItemTemplateRegistry.Template(
      id = 2_000L + rulesId, baseLevel = 1, weight = 1, stackable = false, maxDurability = 0,
      material = ItemMaterial.PAPER, cardRulesId = rulesId, cardRarity = rarity, cardSpecies = species,
    )

  /** Draws cards like any random source, but always rolls [chance] for the Ultra Rare. */
  private class FixedChance(private val chance: Double) : Random(7) {
    override fun nextDouble(): Double {
      return chance
    }
  }

  private companion object {
    const val BOOSTER = 950L
    const val STARTER = 951L
  }
}
