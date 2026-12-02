package net.bestia.zone.item.enchant.altar

import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.item.enchant.ActiveItemEnchantment
import net.bestia.zone.item.enchant.ItemEnchantmentScript
import net.bestia.zone.item.equip.EquipmentSlot
import org.springframework.stereotype.Component

/** Rift Siphon: each kill draws 5% of the wielder's max mana out of the land around it, see `RiftSiphonKills`. */
@Component
class RiftSiphon : ItemEnchantmentScript {

  override fun onWornRecalc(
    context: StatusValueRecalcContext,
    enchantment: ActiveItemEnchantment,
    slot: EquipmentSlot,
  ) {
    if (slot != EquipmentSlot.RIGHT_HAND) return
    context.riftSiphonManaPercent = MANA_PERCENT
  }

  private companion object {
    const val MANA_PERCENT = 5
  }
}
