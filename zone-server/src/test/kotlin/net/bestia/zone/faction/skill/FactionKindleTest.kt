package net.bestia.zone.faction.skill

import io.mockk.mockk
import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.worldevent.rift.RiftGate
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FactionKindleTest {

  private val world = testWorld()
  private val sut = FactionKindle(mockk())

  @Test
  fun `Kindle is refused at once without a ritual's charge`() {
    val caster = world.createEntity { }

    assertEquals(OpError.FACTION_RITE_NEEDS_CHARGE, sut.checkCastStart(world, caster, skillLevel = 1))
  }

  @Test
  fun `Kindle is aimed at a rift gate and at nothing else`() {
    val gate = world.createEntity { id -> add(id, RiftGate(riftId = 4)) }
    val other = world.createEntity { }

    assertNull(sut.checkTarget(world, 1, gate, skillLevel = 1, args = emptyList()))
    assertEquals(OpError.FACTION_NOT_A_RIFT_GATE, sut.checkTarget(world, 1, other, skillLevel = 1, args = emptyList()))
    assertEquals(OpError.FACTION_NOT_A_RIFT_GATE, sut.checkTarget(world, 1, null, skillLevel = 1, args = emptyList()))
  }
}
