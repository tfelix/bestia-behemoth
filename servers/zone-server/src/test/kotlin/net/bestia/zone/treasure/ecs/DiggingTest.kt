package net.bestia.zone.treasure.ecs

import net.bestia.protocol.CastingComponentSmsgProto.CastOutcome
import net.bestia.protocol.CastingComponentSmsgProto.CastWork
import net.bestia.zone.battle.ecs.skill.CastingComponentSMSG
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.treasure.TreasureTrench
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DiggingTest {

  private val trench = TreasureTrench(spotX = 10.5, spotY = 20.5, topZ = 31.0, towardX = 1.0, towardY = 0.0)
  private val digging = Digging(accountId = 1, cache = null, trench = trench, toDepth = 2.0, totalSeconds = 2f)

  @Test
  fun `bystanders are told that it is digging and where the ground is opened`() {
    val message = digging.toEntityMessage(DIGGER, removed = false) as CastingComponentSMSG

    assertEquals(CastWork.CAST_WORK_DIGGING, message.work)
    assertEquals(Vec3L(10, 20, 30), message.targetPosition)
  }

  @Test
  fun `a metre that came out ends as completed, one broken off does not`() {
    assertEquals(CastOutcome.CAST_INTERRUPTED, endOf(digging))

    digging.countdown(2f)

    assertEquals(CastOutcome.CAST_COMPLETED, endOf(digging))
  }

  @Test
  fun `only the finished metre that lays loot open tells of a treasure`() {
    val last = Digging(accountId = 1, cache = null, trench = trench, toDepth = 2.0, totalSeconds = 2f, uncoversLoot = true)
    assertFalse(foundBy(last))

    last.countdown(2f)

    assertTrue(foundBy(last))
    assertFalse((last.toEntityMessage(DIGGER, removed = false) as CastingComponentSMSG).foundTreasure)
  }

  private fun foundBy(digging: Digging): Boolean {
    return (digging.toEntityMessage(DIGGER, removed = true) as CastingComponentSMSG).foundTreasure
  }

  private fun endOf(digging: Digging): CastOutcome {
    return (digging.toEntityMessage(DIGGER, removed = true) as CastingComponentSMSG).outcome
  }

  private companion object {
    const val DIGGER = 5L
  }
}
