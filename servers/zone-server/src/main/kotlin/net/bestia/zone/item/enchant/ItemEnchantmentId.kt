package net.bestia.zone.item.enchant

/**
 * Every enchantment an item instance can carry, by name. Must stay in lockstep with `item_enchantments.yml`;
 * [ItemEnchantmentCatalogBootValidator] fails the boot if they drift, like [net.bestia.zone.battle.status.StatusEffectId].
 */
enum class ItemEnchantmentId(val id: Long) {
  POSTAL_SEAL(1),
  KEEPSAKE_WARD(2),
  ENDOWED_WEAPON(3),

  // The Magic Artisan's Altar enchantments, see AltarEnchantment.
  ELEMENTAL_BRAND(4),
  MANATHIRST(5),
  SPELLSURGE(6),
  EVERLASTING(7),
  REJUVENATION(8),
  THORNWARD(9),
  SPELL_PARRY(10),
  PACKMULES_MANTLE(11),
  LIGHT_TREAD(12),
  MANA_THRIFT(13),
  PACK_BOND(14),
  LUMINANCE(15),
  BOUNTIFUL(16),
  RIFTSTEP(17),
  RIFT_SIPHON(18),
  PRIMORDIAL_AEGIS(19);

  companion object {
    private val byId = entries.associateBy { it.id }

    fun findById(id: Long): ItemEnchantmentId? {
      return byId[id]
    }
  }
}
