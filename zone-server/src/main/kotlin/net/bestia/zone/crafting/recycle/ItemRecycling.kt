package net.bestia.zone.crafting.recycle

import net.bestia.zone.crafting.Recipe
import net.bestia.zone.crafting.RecipeRegistry
import net.bestia.zone.entity.StaticEntityKind
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.material.ItemMaterial
import net.bestia.zone.item.persistence.Item
import org.springframework.stereotype.Component

/**
 * What a piece of gear breaks down into, and where: the inputs of the recipe that makes it, at that recipe's
 * station. Gear no recipe makes breaks down into the base stuff of its material instead.
 */
@Component
class ItemRecycling(
  private val recipes: RecipeRegistry,
  private val itemTemplates: ItemTemplateRegistry,
) {

  /** Everything a recycling could give back, before [RecycleYield] takes its share. */
  data class Breakdown(
    val station: StaticEntityKind?,
    val materials: List<Material>,

    /** Before the crafter's time reduction. */
    val craftSeconds: Float,
  )

  /** A fraction, since a recipe that makes ten arrows put a tenth of its inputs into each. */
  data class Material(val itemId: Long, val amount: Double)

  /** Null for an item that cannot be recycled at all. */
  fun breakdownOf(itemId: Long): Breakdown? {
    val template = itemTemplates.templateOf(itemId) ?: return null
    // Novice gear is handed to every new master, so recycling it would print materials for each one created.
    if (template.type != Item.ItemType.EQUIP || template.stackable || template.bound || template.noviceOnly) {
      return null
    }

    val producer = recipes.producerOf(itemId)
    return if (producer != null) fromRecipe(producer) else fromMaterial(template)
  }

  private fun fromRecipe(producer: Recipe): Breakdown {
    val madePerCraft = producer.output!!.amount.toDouble()
    val goldBarId = itemTemplates.idOf(GOLD_BAR)
    // Worked gold never comes back, so a mint stays the one way from gold to coin. See money-supply.md.
    val materials = producer.inputs
      .filter { it.itemId != goldBarId }
      .map { Material(it.itemId, it.amount / madePerCraft) }

    return Breakdown(producer.station, materials, producer.craftSeconds * TIME_SHARE)
  }

  private fun fromMaterial(template: ItemTemplateRegistry.Template): Breakdown? {
    val scrap = scrapOf(template.material) ?: return null
    val scrapId = itemTemplates.idOf(scrap.identifier) ?: return null
    val scrapWeight = itemTemplates.weightOf(scrapId)?.takeIf { it > 0 } ?: return null
    val amount = (template.weight.toDouble() / scrapWeight).coerceAtMost(MAX_SCRAP)

    return Breakdown(scrap.station, listOf(Material(scrapId, amount)), SCRAP_SECONDS)
  }

  private data class Scrap(val identifier: String, val station: StaticEntityKind)

  /** The station rule of the gear recipe generator: metal is worked at the forge, everything else at the workbench. */
  private fun scrapOf(material: ItemMaterial): Scrap? = when (material) {
    ItemMaterial.METAL -> Scrap("iron_ingot", StaticEntityKind.FORGE)
    ItemMaterial.WOOD -> Scrap("plank", StaticEntityKind.WORKBENCH)
    ItemMaterial.LEATHER -> Scrap("leather", StaticEntityKind.WORKBENCH)
    ItemMaterial.CLOTH -> Scrap("cloth", StaticEntityKind.WORKBENCH)
    ItemMaterial.PAPER -> Scrap("parchment", StaticEntityKind.WORKBENCH)
    ItemMaterial.STONE -> Scrap("loose_stone", StaticEntityKind.WORKBENCH)
    ItemMaterial.GLASS -> Scrap("glass", StaticEntityKind.WORKBENCH)
    ItemMaterial.CRYSTAL -> Scrap("mana_crystal", StaticEntityKind.WORKBENCH)
    ItemMaterial.PLANT, ItemMaterial.FOOD -> null
  }

  private companion object {
    const val GOLD_BAR = "gold_bar"
    const val TIME_SHARE = 0.5f
    const val SCRAP_SECONDS = 4f

    /** Parchment weighs next to nothing, so a heavy tome would otherwise break down into a heap of it. */
    const val MAX_SCRAP = 10.0
  }
}
