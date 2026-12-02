package net.bestia.zone.item.enchant

import net.bestia.zone.battle.gear.ToolKind
import net.bestia.zone.battle.gear.WeaponType
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.item.equip.EquipmentSlot

/** What kind of item an [AltarEnchantment] may be bound into. */
enum class AltarFit {
  WEAPON,
  CASTER_WEAPON,
  ANY_GEAR,
  BODY_ARMOR,
  SHIELD,
  GARMENT,
  FOOTGEAR,
  HEADGEAR,
  ACCESSORY,

  /** A felling axe, a spade or a rod. Not a pickaxe: a second ore is a Mining essence's. */
  TOOL;

  fun admits(item: ItemTemplateRegistry.Template): Boolean {
    val slot = item.equipSlot ?: return false

    return when (this) {
      WEAPON -> item.weaponType != null && item.toolKind == null
      CASTER_WEAPON -> item.weaponType in CASTER_WEAPONS
      ANY_GEAR -> slot != EquipmentSlot.LIGHT_SOURCE
      BODY_ARMOR -> slot == EquipmentSlot.ARMOR
      SHIELD -> slot == EquipmentSlot.LEFT_HAND && item.weaponType == null
      GARMENT -> slot == EquipmentSlot.GARMENT
      FOOTGEAR -> slot == EquipmentSlot.FOOTGEAR
      HEADGEAR -> slot == EquipmentSlot.HEAD_UPPER || slot == EquipmentSlot.HEAD_MID
      ACCESSORY -> slot == EquipmentSlot.ACCESSORY_1 || slot == EquipmentSlot.ACCESSORY_2
      TOOL -> item.toolKind != null && item.toolKind != ToolKind.MINING
    }
  }

  private companion object {
    val CASTER_WEAPONS = setOf(WeaponType.STAFF, WeaponType.WAND, WeaponType.TOME)
  }
}
