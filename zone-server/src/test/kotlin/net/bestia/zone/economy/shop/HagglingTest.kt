package net.bestia.zone.economy.shop

import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.battle.status.CombatValues
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.economy.PersonalPrice
import net.bestia.zone.skill.SkillIds
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class HagglingTest {

  private val world = testWorld()
  private val haggling = Haggling(SkillIds().apply { load(mapOf("M_HAGGLING" to HAGGLING_ID)) })

  @Test
  fun `a bargain band adds its share, and the shop's bounds still hold`() {
    val trader = world.createEntity { id -> add(id, CombatStats(CombatValues.OBJECT_BASELINE.copy(shopSharePercent = 4))) }

    val share = haggling.shareOf(world, trader)

    assertEquals(0.04, share, 1e-9)
    // On top of the best Haggling, the band cannot push past the spread a shop always keeps.
    val price = PersonalPrice.NEUTRAL.haggled(0.10 + share)
    assertEquals(PersonalPrice.MIN_BUY_FACTOR, price.buyFactor, 1e-9)
    assertEquals(PersonalPrice.MAX_SELL_FACTOR, price.sellFactor, 1e-9)
  }

  private companion object {
    const val HAGGLING_ID = 99L
  }
}
