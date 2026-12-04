package net.bestia.zone.item.equip.script

import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.item.equip.EquipmentSlot
import net.bestia.zone.item.stat.ItemStats
import org.springframework.stereotype.Component

/** `items.yml` whisper_of_the_veil: a landed swing may blind its target. */
@Component
class WhisperOfTheVeilScript : StatBonusEquipmentScript() {

  override fun apply(context: StatusValueRecalcContext, slot: EquipmentSlot, upgradeLevel: Int, stats: ItemStats) {
    super.apply(context, slot, upgradeLevel, stats)
    context.addSwingStatusChance(StatusEffectId.BLIND, BLIND_PERCENT)
  }

  private companion object {
    const val BLIND_PERCENT = 4
  }
}
