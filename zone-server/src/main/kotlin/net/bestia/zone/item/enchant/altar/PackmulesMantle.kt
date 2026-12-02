package net.bestia.zone.item.enchant.altar

import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.item.enchant.ActiveItemEnchantment
import net.bestia.zone.item.enchant.ItemEnchantmentScript
import net.bestia.zone.item.equip.EquipmentSlot
import org.springframework.stereotype.Component

/** Packmule's Mantle: +2% carry capacity a point. */
@Component
class PackmulesMantle : ItemEnchantmentScript {

  override fun onWornRecalc(
    context: StatusValueRecalcContext,
    enchantment: ActiveItemEnchantment,
    slot: EquipmentSlot,
  ) {
    context.carryCapacityPercent += PERCENT_PER_POINT * enchantment.strength
  }

  private companion object {
    const val PERCENT_PER_POINT = 2
  }
}
