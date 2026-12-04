package net.bestia.zone.item.equip.script

import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.battle.status.EssenceCast
import net.bestia.zone.battle.status.GearBacklash
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.item.equip.EquipmentSlot
import net.bestia.zone.item.stat.ItemStats
import org.springframework.stereotype.Component

/** `items.yml` skyrender_halberd: a landed blow may call lightning, and the storm now and then finds the hand holding it. */
@Component
class SkyrenderHalberdScript : StatBonusEquipmentScript() {

  override fun apply(context: StatusValueRecalcContext, slot: EquipmentSlot, upgradeLevel: Int, stats: ItemStats) {
    super.apply(context, slot, upgradeLevel, stats)
    context.essenceCasts = context.essenceCasts + BOLT
    context.addBacklash(SHOCK)
  }

  private companion object {
    val BOLT = EssenceCast("M_THUNDER_BOLT", 4, EssenceCast.Trigger.STRIKES, EssenceCast.Spot.FOE)
    val SHOCK = GearBacklash(10, GearBacklash.Bite.Status(StatusEffectId.STUN, 1.0))
  }
}
