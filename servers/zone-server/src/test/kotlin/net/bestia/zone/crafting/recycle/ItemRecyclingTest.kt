package net.bestia.zone.crafting.recycle

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.crafting.CraftingFixture.Companion.recipe
import net.bestia.zone.crafting.Recipe
import net.bestia.zone.crafting.RecipeRegistry
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.material.ItemMaterial
import net.bestia.zone.item.persistence.Item
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ItemRecyclingTest {

  private val templates = mutableMapOf<Long, ItemTemplateRegistry.Template>()
  private val itemTemplates = mockk<ItemTemplateRegistry> {
    every { templateOf(any()) } answers { templates[firstArg<Long>()] }
    every { idOf("gold_bar") } returns GOLD_BAR
    every { idOf("iron_ingot") } returns IRON
    every { idOf("parchment") } returns PARCHMENT
    every { weightOf(IRON) } returns 250
    every { weightOf(PARCHMENT) } returns 3
  }
  private val recipes = RecipeRegistry().apply {
    load(
      listOf(
        recipe(
          id = 1, identifier = "GILDED_SWORD", output = Recipe.ItemStack(SWORD, 1), station = StaticEntityKind.FORGE,
          inputs = listOf(Recipe.ItemStack(IRON, 4), Recipe.ItemStack(GOLD_BAR, 1)), craftSeconds = 30f,
        ),
        recipe(
          id = 2, identifier = "ARROWS", output = Recipe.ItemStack(ARROWS, 10), station = StaticEntityKind.WORKBENCH,
          inputs = listOf(Recipe.ItemStack(IRON, 1)),
        ),
      )
    )
  }
  private val recycling = ItemRecycling(recipes, itemTemplates)

  @Test
  fun `gear breaks down into its recipe's inputs at its station, gold aside, in half the time`() {
    templates[SWORD] = gear(SWORD, ItemMaterial.METAL)

    assertEquals(
      ItemRecycling.Breakdown(StaticEntityKind.FORGE, listOf(ItemRecycling.Material(IRON, 4.0)), craftSeconds = 15f),
      recycling.breakdownOf(SWORD),
    )
  }

  @Test
  fun `one of many made at once holds its share of the inputs`() {
    templates[ARROWS] = gear(ARROWS, ItemMaterial.METAL)

    assertEquals(listOf(ItemRecycling.Material(IRON, 0.1)), recycling.breakdownOf(ARROWS)?.materials)
  }

  @Test
  fun `gear no recipe makes breaks down into its material by weight`() {
    templates[HELMET] = gear(HELMET, ItemMaterial.METAL, weight = 500)
    templates[TOME] = gear(TOME, ItemMaterial.PAPER, weight = 90)

    assertEquals(
      ItemRecycling.Breakdown(StaticEntityKind.FORGE, listOf(ItemRecycling.Material(IRON, 2.0)), craftSeconds = 4f),
      recycling.breakdownOf(HELMET),
    )
    assertEquals(listOf(ItemRecycling.Material(PARCHMENT, 10.0)), recycling.breakdownOf(TOME)?.materials, "capped")
  }

  @Test
  fun `novice, bound, stackable and non-gear items and plants cannot be recycled`() {
    templates[1] = gear(1, ItemMaterial.METAL).copy(noviceOnly = true)
    templates[2] = gear(2, ItemMaterial.METAL).copy(bound = true)
    templates[3] = gear(3, ItemMaterial.METAL).copy(stackable = true)
    templates[4] = gear(4, ItemMaterial.METAL).copy(type = Item.ItemType.ETC)
    templates[5] = gear(5, ItemMaterial.PLANT)

    (1L..5L).forEach { assertNull(recycling.breakdownOf(it), "item $it") }
  }

  private fun gear(id: Long, material: ItemMaterial, weight: Int = 100) = ItemTemplateRegistry.Template(
    id = id, baseLevel = 10, weight = weight, stackable = false, maxDurability = 100, material = material,
    type = Item.ItemType.EQUIP,
  )

  private companion object {
    const val SWORD = 50L
    const val ARROWS = 51L
    const val HELMET = 52L
    const val TOME = 53L
    const val IRON = 60L
    const val GOLD_BAR = 61L
    const val PARCHMENT = 62L
  }
}
