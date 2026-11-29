package net.bestia.zone.worldevent.rift

import net.bestia.zone.ecs.core.testWorld
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RiftSealClaimsTest {

  private val world = testWorld()
  private val sut = RiftSealClaims()

  @Test
  fun `a Dispel on a rift gate names its caster, a Dispel on anything else does not`() {
    val gate = world.createEntity { id -> add(id, RiftGate(riftId = 4)) }
    val other = world.createEntity { }

    sut.lifted(world, gate, caster = 11)
    sut.lifted(world, other, caster = 11)

    assertEquals(RiftSealer(11), world.get(gate, RiftSealer::class))
    assertNull(world.get(other, RiftSealer::class))
  }
}
