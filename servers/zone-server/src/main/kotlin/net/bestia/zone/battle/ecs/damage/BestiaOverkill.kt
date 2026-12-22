package net.bestia.zone.battle.ecs.damage

import net.bestia.zone.config.WorldRulesConfig
import org.springframework.stereotype.Component

/** What a killing blow does beyond killing, by how much of it was more than the bestia had left. */
@Component
class BestiaOverkill(private val rules: WorldRulesConfig) {

  /** Whether an owned bestia is lost for good. */
  fun losesForGood(healthBefore: Int, damage: Int, maxHealth: Int): Boolean {
    return overkills(healthBefore, damage, maxHealth, rules.bestiaLossOverkillShare)
  }

  /** Whether [hits], in the order they landed, tear a wild bestia apart. */
  fun isViolent(healthBefore: Int, hits: List<IncomingDamage.DamageAmount>, maxHealth: Int): Boolean {
    val damage = hits.sumOf { it.amount }

    return killingHitOf(healthBefore, hits)?.critical == true ||
      overkills(healthBefore, damage, maxHealth, rules.violentDeathOverkillShare)
  }

  private fun overkills(healthBefore: Int, damage: Int, maxHealth: Int, share: Float): Boolean {
    val overkill = damage - healthBefore

    return overkill >= maxHealth * share
  }

  private fun killingHitOf(healthBefore: Int, hits: List<IncomingDamage.DamageAmount>): IncomingDamage.DamageAmount? {
    var left = healthBefore

    return hits.firstOrNull { hit ->
      left -= hit.amount
      left <= 0
    }
  }
}
