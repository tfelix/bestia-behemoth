package net.bestia.zone.item.enchant.altar

import net.bestia.zone.battle.Element
import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.item.enchant.ActiveItemEnchantment
import net.bestia.zone.item.enchant.ItemEnchantmentScript
import net.bestia.zone.item.equip.EquipmentSlot
import org.springframework.stereotype.Component

/** Elemental Brand: the weapon in hand strikes with its element, `value`, and +2% damage a point. */
@Component
class ElementalBrand : ItemEnchantmentScript {

  override fun onWornRecalc(
    context: StatusValueRecalcContext,
    enchantment: ActiveItemEnchantment,
    slot: EquipmentSlot,
  ) {
    if (slot != EquipmentSlot.RIGHT_HAND) return
    context.weaponElement = Element.entries[enchantment.value]
    context.addPercent(attack = DAMAGE_PERCENT_PER_POINT * enchantment.strength)
  }

  private companion object {
    const val DAMAGE_PERCENT_PER_POINT = 2
  }
}
