package net.bestia.zone.crafting.recycle

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.battle.status.StatusValues
import net.bestia.zone.crafting.Recipe
import org.junit.jupiter.api.Test
import kotlin.random.Random
import kotlin.test.assertEquals

class RecycleYieldTest {

  @Test
  fun `the older the item, the lower the chance`() {
    assertEquals(0.70f, RecycleYield.chance(itemLevel = 20, attributes = null, scavengerLevel = 0), TOLERANCE)
    assertEquals(0.50f, RecycleYield.chance(itemLevel = 21, attributes = null, scavengerLevel = 0), TOLERANCE)
    assertEquals(0.30f, RecycleYield.chance(itemLevel = 61, attributes = null, scavengerLevel = 0), TOLERANCE)
  }

  @Test
  fun `INT and DEX add a few points and Scavenger ten a level`() {
    val attributes = attributes(intelligence = 40, dexterity = 20)

    assertEquals(0.72f, RecycleYield.chance(itemLevel = 1, attributes = attributes, scavengerLevel = 0), TOLERANCE)
    assertEquals(1.22f, RecycleYield.chance(itemLevel = 1, attributes = attributes, scavengerLevel = 5), TOLERANCE)
  }

  @Test
  fun `DEX and WIL raise the share, which never passes the whole`() {
    assertEquals(0.52, RecycleYield.reclaimShare(itemLevel = 40, attributes(dexterity = 15, willpower = 30)), 1e-6)
    assertEquals(1.0, RecycleYield.reclaimShare(itemLevel = 1, attributes(dexterity = 999)), 1e-6)
  }

  @Test
  fun `fractions round up as often as they are big`() {
    val breakdown = ItemRecycling.Breakdown(
      station = null,
      materials = listOf(ItemRecycling.Material(IRON, 2.0), ItemRecycling.Material(LEATHER, 1.0)),
      craftSeconds = 1f,
    )

    // 1.4 iron and 0.7 leather: the draw decides the fraction.
    assertEquals(
      listOf(Recipe.ItemStack(IRON, 2), Recipe.ItemStack(LEATHER, 1)),
      RecycleYield.materialsOf(breakdown, share = 0.7, random = drawing(0.3)),
    )
    assertEquals(listOf(Recipe.ItemStack(IRON, 1)), RecycleYield.materialsOf(breakdown, share = 0.7, random = drawing(0.9)))
  }

  private fun drawing(value: Double): Random = mockk { every { nextDouble() } returns value }

  private fun attributes(intelligence: Int = 0, dexterity: Int = 0, willpower: Int = 0) =
    StatusValues(strength = 0, vitality = 0, intelligence = intelligence, agility = 0, willpower = willpower, dexterity = dexterity)

  private companion object {
    const val TOLERANCE = 1e-5f
    const val IRON = 1L
    const val LEATHER = 2L
  }
}
