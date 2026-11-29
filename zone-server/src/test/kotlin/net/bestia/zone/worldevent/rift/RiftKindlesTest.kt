package net.bestia.zone.worldevent.rift

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.world.mana.ManaField
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.worldevent.persistence.StoredRift
import net.bestia.zone.worldevent.persistence.StoredRift.Phase
import org.junit.jupiter.api.Test
import org.springframework.context.ApplicationEventPublisher
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RiftKindlesTest {

  private val world = testWorld()
  private val rift = StoredRift(
    phase = Phase.OPEN, stage = 2, reservoir = 1_000.0, opensAtSecond = 10_000, collapsesAtSecond = 50_000,
    provinceIndex = 3,
  ).also { it.id = 4 }
  private val rifts = mockk<Rifts> { every { active() } returns listOf(rift) }
  private val clock = mockk<BestiaClock> {
    every { speedFactor } returns 3.0
    every { now().absoluteSecond } returns 20_000
  }
  private val events = mockk<ApplicationEventPublisher>(relaxed = true)
  private val sut = RiftKindles(rifts, mockk<ManaField>(), RiftConfig(), clock, events)

  private val gate = world.createEntity { id ->
    add(id, RiftGate(riftId = 4))
    add(id, Position.fromVec3(Vec3L(1, 2, 3)))
  }

  @Test
  fun `a Kindle feeds the rift and moves its clock on by an hour`() {
    assertTrue(sut.kindle(world, gate, caster = 11))

    assertEquals(1_050.0, rift.reservoir)
    assertEquals(10_000 - 3 * 3_600L, rift.opensAtSecond)
    assertEquals(50_000 - 3 * 3_600L, rift.collapsesAtSecond)
    assertEquals(1, rift.kindles)
    verify { events.publishEvent(RiftKindledEvent(riftId = 4, provinceIndex = 3, kindlerEntityId = 11, at = Vec3L(1, 2, 3))) }
  }

  @Test
  fun `a rift a Temper holds still cannot be kindled`() {
    rift.temperedUntilSecond = 30_000

    assertFalse(sut.kindle(world, gate, caster = 11))
    assertEquals(1_000.0, rift.reservoir)
  }

  @Test
  fun `nothing but the gate of an open rift can be kindled`() {
    val stone = world.createEntity { }
    rift.phase = Phase.SEALED

    assertFalse(sut.kindle(world, stone, caster = 11))
    assertFalse(sut.kindle(world, gate, caster = 11))
    assertEquals(0, rift.kindles)
  }
}
