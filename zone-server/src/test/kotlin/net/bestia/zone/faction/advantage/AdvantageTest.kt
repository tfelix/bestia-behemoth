package net.bestia.zone.faction.advantage

import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.battle.status.StatusValues
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.faction.FactionConfig
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class AdvantageTest {

  private val config = FactionConfig()

  @Test
  fun `the buff follows the docs' curve toward 20 percent, EXP toward 10, and never reaches it`() {
    val curve = config.advantage

    assertEquals(listOf(5, 12, 16, 19), listOf(80, 240, 400, 1200).map { curve.percentFor(it) })
    assertEquals(listOf(2, 6), listOf(80, 240).map { curve.expPercentFor(it) })
    assertEquals(0, curve.percentFor(0))
  }

  @Test
  fun `each Order's Advantage strengthens its signature and its EXP, by the Advantage Points it carries`() {
    val chaos = grantedBy(ChaosAdvantage(config), points = 240)
    val eternity = grantedBy(EternityAdvantage(config), points = 240)
    val circle = grantedBy(CircleAdvantage(config), points = 240)

    assertEquals(12 to 6, chaos.damageModifiers.dealtVsAny to chaos.expGainPercent)
    assertEquals(12 to 12, eternity.maxHpPercent to eternity.maxManaPercent)
    assertEquals(12 to 12, circle.cooldownRecoveryPercent to circle.hpRegen.percent)
  }

  private fun grantedBy(advantage: Advantage, points: Int): StatusValueRecalcContext {
    val context = StatusValueRecalcContext(StatusValues(10, 10, 10, 10, 10, 10), baseSpeed = 1f)
    advantage.apply(testWorld(), entityId = 1L, context = context, level = points, sourceEntityId = null)

    return context
  }
}
