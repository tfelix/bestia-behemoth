package net.bestia.zone.item.enchant.altar

import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.item.enchant.ActiveItemEnchantment
import net.bestia.zone.item.enchant.ItemEnchantmentScript
import net.bestia.zone.item.equip.EquipmentSlot
import org.springframework.stereotype.Component

/** Riftstep: a dodged blow blinks its wearer 4 tiles away, once a minute, see `RiftstepDodge`. */
@Component
class Riftstep : ItemEnchantmentScript {

  override fun onWornRecalc(
    context: StatusValueRecalcContext,
    enchantment: ActiveItemEnchantment,
    slot: EquipmentSlot,
  ) {
    context.riftstepCooldownSeconds = COOLDOWN_SECONDS
  }

  private companion object {
    const val COOLDOWN_SECONDS = 60
  }
}
