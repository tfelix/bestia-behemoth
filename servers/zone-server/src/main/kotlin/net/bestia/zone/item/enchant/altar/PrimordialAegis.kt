package net.bestia.zone.item.enchant.altar

import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.item.enchant.ActiveItemEnchantment
import net.bestia.zone.item.enchant.ItemEnchantmentScript
import net.bestia.zone.item.equip.EquipmentSlot
import org.springframework.stereotype.Component

/**
 * Primordial Aegis: a killing blow leaves 1 HP instead, once every 5 minutes. The shorter cooldown of it and
 * Unbreakable wins.
 */
@Component
class PrimordialAegis : ItemEnchantmentScript {

  override fun onWornRecalc(
    context: StatusValueRecalcContext,
    enchantment: ActiveItemEnchantment,
    slot: EquipmentSlot,
  ) {
    val current = context.lastStandCooldownSeconds
    context.lastStandCooldownSeconds = if (current > 0) minOf(current, COOLDOWN_SECONDS) else COOLDOWN_SECONDS
  }

  private companion object {
    const val COOLDOWN_SECONDS = 300
  }
}
