package net.bestia.zone.item.enchant.altar

import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.item.enchant.ActiveItemEnchantment
import net.bestia.zone.item.enchant.ItemEnchantmentScript
import net.bestia.zone.item.equip.EquipmentSlot
import org.springframework.stereotype.Component

/** Spell Parry: a 0.5% chance a point to cancel a spell aimed at the bearer alone. */
@Component
class SpellParry : ItemEnchantmentScript {

  override fun onWornRecalc(
    context: StatusValueRecalcContext,
    enchantment: ActiveItemEnchantment,
    slot: EquipmentSlot,
  ) {
    context.spellParryPermille += PERMILLE_PER_POINT * enchantment.strength
  }

  private companion object {
    const val PERMILLE_PER_POINT = 5
  }
}
