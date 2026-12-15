package net.bestia.zone.item.enchant.altar

import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.item.enchant.ActiveItemEnchantment
import net.bestia.zone.item.enchant.ItemEnchantmentScript
import net.bestia.zone.item.equip.EquipmentSlot
import org.springframework.stereotype.Component

/** Rejuvenation: 0.5% of max HP a point every 10 s, in a fight too; `RejuvenationSystem` gives it. */
@Component
class Rejuvenation : ItemEnchantmentScript {

  override fun onWornRecalc(
    context: StatusValueRecalcContext,
    enchantment: ActiveItemEnchantment,
    slot: EquipmentSlot,
  ) {
    context.rejuvenationPermille += PERMILLE_PER_POINT * enchantment.strength
  }

  private companion object {
    const val PERMILLE_PER_POINT = 5
  }
}
