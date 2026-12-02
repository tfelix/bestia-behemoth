package net.bestia.zone.item.enchant

import net.bestia.zone.battle.Element

/**
 * What a Magic Artisan binds at an Enchantment Altar: one per item, for good, and no Dispel breaks it. Each binding
 * recipe names one of these and an [AltarTier]; `genEnchantRecipes` writes a recipe for every pair.
 *
 * The four brands share one [ItemEnchantmentId] and keep their element in [ActiveItemEnchantment.value], like an
 * endow. Each enchantment's [signature] is the material that tells it apart in a recipe: the crystal and the Altar
 * Focus only set the tier.
 */
enum class AltarEnchantment(
  val id: ItemEnchantmentId,
  val fit: AltarFit,
  val signature: String,
  val element: Element? = null,
  /** A Riftborn enchantment has a fixed effect and is bound with a Primordial Riftborn Crystal only. */
  val riftborn: Boolean = false,
) {
  FIRE_BRAND(ItemEnchantmentId.ELEMENTAL_BRAND, AltarFit.WEAPON, "ember_core", Element.FIRE),
  FROST_BRAND(ItemEnchantmentId.ELEMENTAL_BRAND, AltarFit.WEAPON, "frost_crystal", Element.WATER),
  STORM_BRAND(ItemEnchantmentId.ELEMENTAL_BRAND, AltarFit.WEAPON, "storm_feather", Element.WIND),
  STONE_BRAND(ItemEnchantmentId.ELEMENTAL_BRAND, AltarFit.WEAPON, "earth_crystal", Element.EARTH),
  MANATHIRST(ItemEnchantmentId.MANATHIRST, AltarFit.WEAPON, "mana_herb"),
  SPELLSURGE(ItemEnchantmentId.SPELLSURGE, AltarFit.CASTER_WEAPON, "mana_ink"),
  EVERLASTING(ItemEnchantmentId.EVERLASTING, AltarFit.ANY_GEAR, "steel_ingot"),
  REJUVENATION(ItemEnchantmentId.REJUVENATION, AltarFit.BODY_ARMOR, "herbal_extract"),
  THORNWARD(ItemEnchantmentId.THORNWARD, AltarFit.BODY_ARMOR, "thornvine"),
  SPELL_PARRY(ItemEnchantmentId.SPELL_PARRY, AltarFit.SHIELD, "silver_ingot"),
  PACKMULES_MANTLE(ItemEnchantmentId.PACKMULES_MANTLE, AltarFit.GARMENT, "fine_leather"),
  LIGHT_TREAD(ItemEnchantmentId.LIGHT_TREAD, AltarFit.FOOTGEAR, "feather"),
  MANA_THRIFT(ItemEnchantmentId.MANA_THRIFT, AltarFit.HEADGEAR, "pure_mana_essence"),
  PACK_BOND(ItemEnchantmentId.PACK_BOND, AltarFit.ACCESSORY, "sharp_fang"),
  LUMINANCE(ItemEnchantmentId.LUMINANCE, AltarFit.ACCESSORY, "glowcap"),
  BOUNTIFUL(ItemEnchantmentId.BOUNTIFUL, AltarFit.TOOL, "resin"),
  RIFTSTEP(ItemEnchantmentId.RIFTSTEP, AltarFit.FOOTGEAR, "tempest_ray", riftborn = true),
  RIFT_SIPHON(ItemEnchantmentId.RIFT_SIPHON, AltarFit.WEAPON, "shadow_shard", riftborn = true),
  PRIMORDIAL_AEGIS(ItemEnchantmentId.PRIMORDIAL_AEGIS, AltarFit.BODY_ARMOR, "star_core", riftborn = true);

  /** The tiers it can be bound at: the five crystal tiers, or Riftborn alone. */
  val tiers: List<AltarTier>
    get() {
      return if (riftborn) listOf(AltarTier.RIFTBORN) else AltarTier.entries.filter { it != AltarTier.RIFTBORN }
    }

  /** What a binding at [tier] writes onto the item. Permanent: no end, and nothing dispels it. */
  fun bound(tier: AltarTier): ActiveItemEnchantment {
    return ActiveItemEnchantment(id, strength = tier.points, value = element?.ordinal ?: 0)
  }

  companion object {
    /** Every kind the Altar binds; an item holds at most one of them. */
    val IDS: Set<ItemEnchantmentId> = entries.map { it.id }.toSet()
  }
}
