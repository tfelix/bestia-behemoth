package net.bestia.zone.item.enchant

/**
 * The crystal a binding burns, and with it the strength: points, like an essence's gem, and the lowest item level it
 * takes, like a gem does. Riftborn enchantments have fixed effects; their points only mark the tier.
 */
enum class AltarTier(
  val crystal: String,
  val focus: String,
  val points: Int,
  val minItemLevel: Int,
  /** The Magic Artisan rank that may bind at this tier. */
  val artisanLevel: Int,
  /** Before Magic Artisan's +4% a rank and the crafter's DEX and WIL. */
  val baseChance: Float,
) {
  BLUE("blue_mana_crystal", "blue_altar_focus", 3, minItemLevel = 0, artisanLevel = 1, baseChance = 0.60f),
  YELLOW("yellow_mana_crystal", "yellow_altar_focus", 5, minItemLevel = 1, artisanLevel = 3, baseChance = 0.50f),
  RED("red_mana_crystal", "red_altar_focus", 8, minItemLevel = 21, artisanLevel = 5, baseChance = 0.40f),
  BLACKSTAR("blackstar_crystal", "blackstar_altar_focus", 11, minItemLevel = 41, artisanLevel = 7, baseChance = 0.30f),
  ETERNITY("crystal_of_eternity", "eternity_altar_focus", 15, minItemLevel = 61, artisanLevel = 9, baseChance = 0.20f),
  RIFTBORN("primordial_riftborn_crystal", "riftborn_altar_focus", 20, minItemLevel = 81, artisanLevel = 10, baseChance = 0.15f);

  companion object {
    fun ofPoints(points: Int): AltarTier? {
      return entries.firstOrNull { it.points == points }
    }
  }
}
