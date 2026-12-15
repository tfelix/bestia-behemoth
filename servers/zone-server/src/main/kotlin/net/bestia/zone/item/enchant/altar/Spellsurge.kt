package net.bestia.zone.item.enchant.altar

import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.item.enchant.ActiveItemEnchantment
import net.bestia.zone.item.enchant.ItemEnchantmentScript
import net.bestia.zone.item.equip.EquipmentSlot
import org.springframework.stereotype.Component

/** Spellsurge: +1.5% magic attack a point, from a staff, a wand or a tome. */
@Component
class Spellsurge : ItemEnchantmentScript {

  override fun onWornRecalc(
    context: StatusValueRecalcContext,
    enchantment: ActiveItemEnchantment,
    slot: EquipmentSlot,
  ) {
    context.addMagicAttackPercent(enchantment.strength * HALF_PERCENTS_PER_POINT / 2)
  }

  private companion object {
    const val HALF_PERCENTS_PER_POINT = 3
  }
}
