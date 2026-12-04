package net.bestia.zone.economy.shop

import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.ecs.core.World
import net.bestia.zone.skill.OwnerSkills
import net.bestia.zone.skill.SkillId
import net.bestia.zone.skill.SkillIds
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * Haggling: a Trader pays 2% less and is paid 2% more per level at a merchant. Gear like the Band of a Thousand
 * Bargains adds its own share; `PersonalPrice` still bounds the sum.
 */
@Component
class Haggling(private val skillIds: SkillIds) {

  private val hagglingId: Long? get() = skillIds[SkillId.M_HAGGLING]

  fun shareOf(world: World, traderId: EntityId): Double {
    val level = hagglingId?.let { OwnerSkills.levelOf(world, traderId, it) } ?: 0
    val gearPercent = world.get(traderId, CombatStats::class)?.values?.shopSharePercent ?: 0

    return level * SHARE_PER_LEVEL + gearPercent / 100.0
  }

  private companion object {
    const val SHARE_PER_LEVEL = 0.02
  }
}
