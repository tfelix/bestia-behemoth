package net.bestia.zone.faction

import net.bestia.worldgen.core.Faction
import net.bestia.zone.battle.status.StatusValueRecalcContext

/** What each Order's buffs strengthen, see factions.md#signature-strengths: offense, endurance or tempo. */
object SignatureStrength {

  fun grant(faction: Faction, context: StatusValueRecalcContext, percent: Int) {
    when (faction) {
      Faction.CHAOS -> context.addDamageDealt(percent, anyTarget = true)
      Faction.ETERNITY -> context.addMaxPools(hpPercent = percent, manaPercent = percent)
      Faction.CIRCLE -> {
        context.addCooldownRecovery(percent)
        context.addHpRegen(percent = percent)
        context.addManaRegen(percent = percent)
      }
    }
  }
}
