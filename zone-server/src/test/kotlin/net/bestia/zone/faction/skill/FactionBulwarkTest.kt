package net.bestia.zone.faction.skill

import io.mockk.mockk
import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.battle.ecs.effects.ActiveStatusEffect
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.worldevent.rift.RiftBulwark
import net.bestia.zone.worldevent.rift.RiftGate
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FactionBulwarkTest {

  private val world = testWorld()
  private val sut = FactionBulwark(mockk())

  @Test
  fun `Bulwark needs no ritual's charge`() {
    val caster = world.createEntity { }

    assertNull(sut.checkCastStart(world, caster, skillLevel = 1))
  }

  @Test
  fun `Bulwark is cast at a gate whose seal window is open and was not held open before`() {
    val open = gate(windowOpen = true)
    val closed = gate(windowOpen = false)
    val held = gate(windowOpen = true).also { world.add(it, RiftBulwark(casterId = 3)) }

    assertNull(sut.checkTarget(world, 1, open, skillLevel = 1, args = emptyList()))
    assertEquals(OpError.FACTION_NO_SEAL_WINDOW, sut.checkTarget(world, 1, closed, skillLevel = 1, args = emptyList()))
    assertEquals(OpError.FACTION_SEAL_WINDOW_HELD, sut.checkTarget(world, 1, held, skillLevel = 1, args = emptyList()))
  }

  private fun gate(windowOpen: Boolean): Long {
    return world.createEntity { id ->
      add(id, RiftGate(riftId = 4))
      val effects = StatusEffects()
      if (windowOpen) {
        effects.activeEffects += ActiveStatusEffect(StatusEffectId.RIFT_SEAL_WINDOW.id, level = 1, remainingSeconds = 600f)
      }
      add(id, effects)
    }
  }
}
