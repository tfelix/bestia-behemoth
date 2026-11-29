package net.bestia.zone.worldevent.rift

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.battle.ecs.effects.ActiveStatusEffect
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.worldevent.persistence.StoredRift
import net.bestia.zone.worldevent.persistence.StoredRift.Phase
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RiftBulwarksTest {

  private val world = testWorld()
  private val rift = StoredRift(phase = Phase.OPEN, formedAtSecond = 0, opensAtSecond = 0).also {
    it.id = 4
    it.sealWindowEndsAtSecond = NOW + 600
  }
  private val rifts = mockk<Rifts> { every { active() } returns listOf(rift) }
  private val clock = mockk<BestiaClock> {
    every { speedFactor } returns 3.0
    every { now().absoluteSecond } returns NOW
  }
  private val sut = RiftBulwarks(rifts, RiftConfig(bulwarkRealMinutes = 15.0), clock)

  @Test
  fun `a Bulwark keeps the seal window open 15 real minutes longer, on the rift and on the gate alike`() {
    val gate = gate(windowSecondsLeft = 200f)

    assertTrue(sut.bulwark(world, gate, caster = 11))

    assertEquals(NOW + 600 + 3 * 900L, rift.sealWindowEndsAtSecond)
    assertEquals(200f + 900f, windowOf(gate)?.remainingSeconds)
    assertEquals(RiftBulwark(11), world.get(gate, RiftBulwark::class))
  }

  @Test
  fun `a window is held open longer only once`() {
    val gate = gate(windowSecondsLeft = 200f)
    sut.bulwark(world, gate, caster = 11)

    assertFalse(sut.bulwark(world, gate, caster = 12))
    assertEquals(NOW + 600 + 3 * 900L, rift.sealWindowEndsAtSecond)
  }

  @Test
  fun `a gate without an open window cannot be held`() {
    val gate = world.createEntity { id -> add(id, RiftGate(riftId = 4)) }

    assertFalse(sut.bulwark(world, gate, caster = 11))
    assertEquals(NOW + 600, rift.sealWindowEndsAtSecond)
  }

  private fun gate(windowSecondsLeft: Float): Long {
    return world.createEntity { id ->
      add(id, RiftGate(riftId = 4))
      add(id, StatusEffects().also { it.activeEffects += window(windowSecondsLeft) })
    }
  }

  private fun window(secondsLeft: Float): ActiveStatusEffect {
    return ActiveStatusEffect(definitionId = StatusEffectId.RIFT_SEAL_WINDOW.id, level = 1, remainingSeconds = secondsLeft)
  }

  private fun windowOf(gate: Long): ActiveStatusEffect? {
    return world.get(gate, StatusEffects::class)?.activeEffects?.firstOrNull { it.definitionId == StatusEffectId.RIFT_SEAL_WINDOW.id }
  }

  private companion object {
    const val NOW = 20_000L
  }
}
