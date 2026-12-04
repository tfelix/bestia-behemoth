package net.bestia.zone.item.equip.script

import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.battle.status.GearBacklash
import net.bestia.zone.item.equip.EquipmentSlot
import net.bestia.zone.item.stat.ItemStats
import org.springframework.stereotype.Component

/** `items.yml` ring_of_the_hollow_king: blood flows back to its wearer, and now and then mana flows out. */
@Component
class RingOfTheHollowKingScript : StatBonusEquipmentScript() {

  override fun apply(context: StatusValueRecalcContext, slot: EquipmentSlot, upgradeLevel: Int, stats: ItemStats) {
    super.apply(context, slot, upgradeLevel, stats)
    context.leechPermille += LEECH_PERMILLE
    context.addBacklash(HOLLOW)
  }

  private companion object {
    const val LEECH_PERMILLE = 20
    val HOLLOW = GearBacklash(10, GearBacklash.Bite.ManaLoss(10))
  }
}
