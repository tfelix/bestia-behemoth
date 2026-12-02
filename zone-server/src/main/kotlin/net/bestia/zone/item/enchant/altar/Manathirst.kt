package net.bestia.zone.item.enchant.altar

import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.item.enchant.ActiveItemEnchantment
import net.bestia.zone.item.enchant.ItemEnchantmentScript
import net.bestia.zone.item.equip.EquipmentSlot
import org.springframework.stereotype.Component

/** Manathirst: 0.4% of the damage dealt comes back as mana, a point, like a Leech essence does health. */
@Component
class Manathirst : ItemEnchantmentScript {

  override fun onWornRecalc(
    context: StatusValueRecalcContext,
    enchantment: ActiveItemEnchantment,
    slot: EquipmentSlot,
  ) {
    if (slot != EquipmentSlot.RIGHT_HAND) return
    context.manaLeechPermille += PERMILLE_PER_POINT * enchantment.strength
  }

  private companion object {
    const val PERMILLE_PER_POINT = 4
  }
}
