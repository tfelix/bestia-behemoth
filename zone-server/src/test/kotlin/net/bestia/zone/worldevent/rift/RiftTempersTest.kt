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
import net.bestia.zone.world.mana.ManaField
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.worldevent.persistence.StoredRift
import net.bestia.zone.worldevent.persistence.StoredRift.Phase
import org.junit.jupiter.api.Test
import org.springframework.context.ApplicationEventPublisher
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RiftTempersTest {

  private val world = testWorld()
  private val rift = StoredRift(phase = Phase.OPEN, stage = 2, provinceIndex = 3).also { it.id = 4 }
  private val rifts = mockk<Rifts> { every { active() } returns listOf(rift) }
  private val statusEffects = mockk<StatusEffectService>(relaxed = true)
  private val clock = mockk<BestiaClock> {
    every { speedFactor } returns 3.0
    every { now().absoluteSecond } returns NOW
  }
  private val events = mockk<ApplicationEventPublisher>(relaxed = true)
  private val sut = RiftTempers(rifts, mockk<ManaField>(), statusEffects, clock, events)

  private val gate = world.createEntity { id ->
    add(id, RiftGate(riftId = 4))
    add(id, Position.fromVec3(Vec3L(1, 2, 3)))
  }

  @Test
  fun `a Temper holds the rift still for 8 hours at the ritual's Potency`() {
    assertTrue(sut.temper(world, gate, caster = 11, potency = 150))

    assertEquals(NOW + 8 * HOUR, rift.temperedUntilSecond)
    assertEquals(150, rift.temperPotency)
    assertEquals(NOW + HOUR, rift.nextTemperDeedSecond)
    assertEquals(1, rift.tempers)
    verify { statusEffects.applyEffect(world, gate, StatusEffectId.RIFT_TEMPERED, 1, durationSeconds = 8 * 3600.0, potency = 150) }
    verify { events.publishEvent(RiftTemperedEvent(riftId = 4, provinceIndex = 3, tempererEntityId = 11, at = Vec3L(1, 2, 3))) }
  }

  @Test
  fun `a renewal starts the 8 hours again but keeps the hourly deeds in step`() {
    rift.temperedUntilSecond = NOW + HOUR
    rift.nextTemperDeedSecond = NOW + HOUR / 2

    sut.temper(world, gate, caster = 11, potency = 150)

    assertEquals(NOW + 8 * HOUR, rift.temperedUntilSecond)
    assertEquals(NOW + HOUR / 2, rift.nextTemperDeedSecond)
  }

  @Test
  fun `the gate of a closed rift cannot be tempered`() {
    rift.phase = Phase.SEALED

    assertFalse(sut.temper(world, gate, caster = 11, potency = 150))
  }

  @Test
  fun `every hour the stasis holds is told once`() {
    temperedUntil(NOW + 8 * HOUR, nextDeed = NOW + HOUR)
    holdOnGate()

    sut.tend(world, rift, gate, now = NOW + HOUR - 1)
    sut.tend(world, rift, gate, now = NOW + HOUR)
    sut.tend(world, rift, gate, now = NOW + HOUR + 60)

    verify(exactly = 1) { events.publishEvent(RiftTemperHeldEvent(riftId = 4, provinceIndex = 3)) }
    assertEquals(NOW + 2 * HOUR, rift.nextTemperDeedSecond)
  }

  @Test
  fun `a Dispel that lifted the hold ends the stasis`() {
    temperedUntil(NOW + 8 * HOUR, nextDeed = NOW + HOUR)

    sut.tend(world, rift, gate, now = NOW + 60)

    assertFalse(rift.isTempered(NOW + 60))
    assertEquals(0, rift.temperedUntilSecond)
  }

  @Test
  fun `the stasis ends when its hours are up`() {
    temperedUntil(NOW + HOUR, nextDeed = NOW + 2 * HOUR)
    holdOnGate()

    sut.tend(world, rift, gate, now = NOW + HOUR)

    assertEquals(0, rift.temperedUntilSecond)
  }

  @Test
  fun `a gate put up again carries the stasis on for the time it has left`() {
    temperedUntil(NOW + HOUR, nextDeed = NOW + HOUR)
    rift.temperPotency = 150

    sut.dress(world, rift, gate, now = NOW)

    verify { statusEffects.applyEffect(world, gate, StatusEffectId.RIFT_TEMPERED, 1, durationSeconds = 3600.0, potency = 150) }
  }

  private fun temperedUntil(until: Long, nextDeed: Long) {
    rift.temperedUntilSecond = until
    rift.nextTemperDeedSecond = nextDeed
  }

  private fun holdOnGate() = world.add(gate, StatusEffects().apply {
    applyEffect(StatusEffectId.RIFT_TEMPERED.id, StackBehavior.REFRESH_DURATION, 1, null, durationSeconds = 28_800.0, isSyncedToClient = false)
  })

  private companion object {
    const val NOW = 100_000L
    const val HOUR = 3 * 3600L
  }
}
