package net.bestia.zone.item

import net.bestia.zone.battle.gear.ArmorType
import net.bestia.zone.battle.gear.WeaponType
import net.bestia.zone.item.equip.EquipmentSlot
import net.bestia.zone.item.persistence.Item.ItemType

/** What the equip rules read of a catalogue item, be it the database row or the copy the tick has in memory. */
interface Wearable {
  val id: Long
  val type: ItemType
  val equipSlot: EquipmentSlot?
  val minLevel: Int
  val noviceOnly: Boolean
  val armorType: ArmorType?
  val weaponType: WeaponType?
  val twoHanded: Boolean

  /**
   * Whether this item may be worn in [slot]. An accessory declares [EquipmentSlot.ACCESSORY_1] and fits
   * [EquipmentSlot.ACCESSORY_2] too, so a master can wear two rings, and a dual-wieldable weapon fits the left hand
   * as a second weapon. Every other item has exactly one slot. Whether the wearer may hold a second weapon is the
   * equip rules' question, see `EquipmentService`.
   */
  fun isWornIn(slot: EquipmentSlot): Boolean {
    if (type != ItemType.EQUIP) {
      return false
    }

    return equipSlot == slot ||
      (equipSlot == EquipmentSlot.ACCESSORY_1 && slot == EquipmentSlot.ACCESSORY_2) ||
      (slot == EquipmentSlot.LEFT_HAND && weaponType?.isDualWieldable == true)
  }
}
