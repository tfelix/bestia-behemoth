package net.bestia.zone.faction.blessing

import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.battle.ecs.effects.ActiveStatusEffect
import net.bestia.zone.battle.status.RemovalReason
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.battle.status.StatusEffectTickContext
import net.bestia.zone.battle.status.StatusValueRecalcContext
import net.bestia.zone.battle.status.StatusValues
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.faction.FactionConfig
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PaidBlessingsTest {

  private val world = testWorld()
  private val service = mockk<StatusEffectService>(relaxed = true)
  private val config = FactionConfig(
    temples = FactionConfig.Temples(insightMinutes = 60, insightExpPercent = 10, lastRitesMinutes = 120)
  )

  @Test
  fun `Pilgrim's Insight raises the EXP gained for as long as the priest says`() {
    val values = recalcContext()

    PilgrimsInsight(config).apply(world, 7L, values, ActiveStatusEffect(StatusEffectId.PILGRIMS_INSIGHT.id, 1, 1f))

    assertEquals(10, values.expGainPercent)
    assertEquals(3600.0, PilgrimsInsight(config).durationSeconds(1))
  }

  @Test
  fun `Last Rites spare the EXP of one death, and end once that death is charged`() {
    val sut = LastRites(config)
    val bearer = world.createEntity { }
    val values = recalcContext()
    sut.apply(world, bearer, values, rites())
    assertTrue(values.keepsExpOnDeath)
    assertEquals(7200.0, sut.durationSeconds(1))

    sut.onTick(StatusEffectTickContext(world, bearer, rites(), service))
    world.add(bearer, Dead())
    sut.onTick(StatusEffectTickContext(world, bearer, rites(), service))
    verify(exactly = 0) { service.removeEffect(any(), any(), any(), any()) }

    world.get(bearer, Dead::class)!!.resolved = true
    sut.onTick(StatusEffectTickContext(world, bearer, rites(), service))
    verify { service.removeEffect(world, bearer, StatusEffectId.LAST_RITES.id, RemovalReason.CANCELLED) }
  }

  private fun rites() = ActiveStatusEffect(StatusEffectId.LAST_RITES.id, 1, 1f)

  private fun recalcContext() = StatusValueRecalcContext(StatusValues(10, 10, 10, 10, 10, 10), baseSpeed = 1f)
}
