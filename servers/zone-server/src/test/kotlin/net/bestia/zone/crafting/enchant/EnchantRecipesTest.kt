package net.bestia.zone.crafting.enchant

import net.bestia.zone.crafting.CraftingCatalog
import net.bestia.zone.crafting.RecipeEffect
import net.bestia.zone.item.enchant.AltarEnchantment
import net.bestia.zone.item.enchant.AltarTier
import org.springframework.core.io.ClassPathResource
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EnchantRecipesTest {

  private val catalog = CraftingCatalog.shipped

  @Test
  fun `the committed bindings are what the generator writes`() {
    val committed = ClassPathResource(EnchantRecipeGenerator.OUTPUT_FILE).inputStream
      .use { String(it.readAllBytes()) }.replace("\r\n", "\n")
    val resources = File("src/main/resources")

    assertEquals(committed, EnchantRecipeGenerator.generate(committed, EnchantRecipeGenerator.otherMaxId(resources)))
  }

  @Test
  fun `every enchantment is bound at each of its tiers, Riftborn ones at Riftborn alone`() {
    val bindings = catalog.recipes.all().mapNotNull { it.binding }

    assertEquals(AltarEnchantment.entries.sumOf { it.tiers.size }, bindings.size)
    AltarEnchantment.entries.filter { it.riftborn }.forEach { riftborn ->
      assertEquals(listOf(AltarTier.RIFTBORN), bindings.filter { it.enchantment == riftborn }.map { it.tier })
    }
  }

  @Test
  fun `a binding takes at most three ingredients and the rank its tier needs`() {
    catalog.recipes.all().filter { it.effect == RecipeEffect.BIND_ENCHANTMENT }.forEach { recipe ->
      val distinct = recipe.inputs.map { it.itemId }.distinct().size
      assertTrue(distinct <= 3, "${recipe.identifier} takes too many ingredients")
      assertEquals(recipe.binding!!.tier.artisanLevel, recipe.requiredSkillLevel, recipe.identifier)
    }
  }

  @Test
  fun `no binding shares an id with another recipe`() {
    val ids = catalog.recipes.all().map { it.id }

    assertEquals(ids.size, ids.toSet().size)
  }
}
