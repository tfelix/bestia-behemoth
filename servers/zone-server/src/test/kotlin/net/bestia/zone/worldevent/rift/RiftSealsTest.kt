package net.bestia.zone.worldevent.rift

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.status.StackBehavior
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.prop.WorldObjectResidencyService
import net.bestia.zone.prop.WorldObjectSite
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.world.time.BestiaDateTime
import net.bestia.zone.worldevent.persistence.StoredRift
import net.bestia.zone.worldevent.persistence.StoredRift.Phase
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.context.ApplicationEventPublisher

class RiftSealsTest {

  private val world = testWorld()
  private val statusEffects = mockk<StatusEffectService>(relaxed = true)
  private val site = mockk<WorldObjectSite>()
  private val sealStones = mockk<SealStones> { every { raise(any(), any(), any()) } returns site }
  private val residency = mockk<WorldObjectResidencyService>(relaxed = true)
  private val clock = mockk<BestiaClock> {
    every { speedFactor } returns 3.0
    every { now() } returns BestiaDateTime(1, 1, 1, 0, 0, 0)
  }
  private val events = mockk<ApplicationEventPublisher>(relaxed = true)
  private val sut = RiftSeals(RiftConfig(), statusEffects, sealStones, residency, clock, events)

  private val gate = world.createEntity { id -> add(id, Position.fromVec3(Vec3L(100, 200, 5))) }
  private val rift = StoredRift(phase = Phase.OPEN, stage = 3, reservoir = 5_000.0, anchorSlain = true, provinceIndex = 9)
    .also { it.id = 4 }

  @Test
  fun `the anchor's fall opens a seal window at the rift's Potency`() {
    assertFalse(sut.tend(world, rift, gate, now = 1_000))

    verify { statusEffects.applyEffect(world, gate, StatusEffectId.RIFT_SEAL_WINDOW, 1, potency = 100 + 30 * 3) }
    assertEquals(1_000 + 30 * 60 * 3L, rift.sealWindowEndsAtSecond)
  }

  @Test
  fun `lifting the hold in time seals the rift into a stone at the gate`() {
    sut.tend(world, rift, gate, now = 1_000)

    assertTrue(sut.tend(world, rift, gate, now = 1_060), "no hold on the gate any more: it was dispelled")

    assertEquals(Phase.SEALED, rift.phase)
    assertEquals(0.0, rift.reservoir)
    verify { sealStones.raise(Vec3L(100, 200, 5), 5_000.0, any()) }
    verify { residency.placeNow(world, site) }
  }

  @Test
  fun `the seal is told with the caster whose Dispel lifted the hold`() {
    world.add(gate, RiftSealer(casterId = 77))
    sut.tend(world, rift, gate, now = 1_000)
    world.add(gate, RiftSealer(casterId = 11))

    sut.tend(world, rift, gate, now = 1_060)

    verify { events.publishEvent(RiftSealedEvent(riftId = 4, provinceIndex = 9, sealerEntityId = 11, at = Vec3L(100, 200, 5))) }
  }

  @Test
  fun `a caster from before the window opened is not the sealer`() {
    world.add(gate, RiftSealer(casterId = 77))
    sut.tend(world, rift, gate, now = 1_000)

    sut.tend(world, rift, gate, now = 1_060)

    verify { events.publishEvent(RiftSealedEvent(riftId = 4, provinceIndex = 9, sealerEntityId = null, at = Vec3L(100, 200, 5))) }
  }

  @Test
  fun `no seal takes while a Temper holds the rift, the window closes again for its time left`() {
    sut.tend(world, rift, gate, now = 1_000)
    rift.temperedUntilSecond = 50_000

    assertFalse(sut.tend(world, rift, gate, now = 1_060), "the hold was dispelled, but the rift stands still")

    assertEquals(Phase.OPEN, rift.phase)
    verify { statusEffects.applyEffect(world, gate, StatusEffectId.RIFT_SEAL_WINDOW, 1, durationSeconds = (30 * 60 * 3 - 60) / 3.0, potency = 190) }
  }

  @Test
  fun `a window that passes calls the anchor again at the next stage`() {
    sut.tend(world, rift, gate, now = 1_000)
    holdOnGate()

    assertFalse(sut.tend(world, rift, gate, now = 1_060), "still held")
    assertFalse(sut.tend(world, rift, gate, now = 1_000 + 30 * 60 * 3L))

    assertEquals(Phase.OPEN, rift.phase)
    assertFalse(rift.anchorSlain)
    assertEquals(4, rift.nextAnchorStage)
  }

  @Test
  fun `a Bulwark holds one window only, the next window may be held again`() {
    world.add(gate, RiftBulwark(casterId = 5))
    sut.tend(world, rift, gate, now = 1_000)

    assertFalse(world.has(gate, RiftBulwark::class))
  }

  private fun holdOnGate() = world.add(gate, StatusEffects().apply {
    applyEffect(StatusEffectId.RIFT_SEAL_WINDOW.id, StackBehavior.IGNORE_IF_PRESENT, 1, null, durationSeconds = 1800.0, isSyncedToClient = false)
  })
}
