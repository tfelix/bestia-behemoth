package net.bestia.zone.faction.ascendancy

import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.battle.status.StatusValues
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.faction.FactionConfig
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

/** Each Order's Ascendancy grants three percent of its signature strength. */
class AscendancyTest {

  private val config = FactionConfig()

  @Test
  fun `Chaos deals more damage to anything`() {
    val context = grantedBy(ChaosAscendancy(config))

    assertEquals(3, context.damageModifiers.dealtVsAny)
  }

  @Test
  fun `Eternity has more max HP and max mana`() {
    val context = grantedBy(EternityAscendancy(config))

    assertEquals(3, context.maxHpPercent)
    assertEquals(3, context.maxManaPercent)
  }

  @Test
  fun `the Circle recovers from cooldowns and regenerates faster`() {
    val context = grantedBy(CircleAscendancy(config))

    assertEquals(3, context.cooldownRecoveryPercent)
    assertEquals(3, context.hpRegen.percent)
    assertEquals(3, context.manaRegen.percent)
  }

  private fun grantedBy(ascendancy: Ascendancy): StatusValueRecalcContext {
    val context = StatusValueRecalcContext(StatusValues(10, 10, 10, 10, 10, 10), baseSpeed = 1f)
    ascendancy.apply(testWorld(), entityId = 1L, context = context, level = 1, sourceEntityId = null)

    return context
  }
}
