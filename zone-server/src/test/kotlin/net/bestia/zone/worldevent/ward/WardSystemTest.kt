package net.bestia.zone.worldevent.ward

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.ecs.core.World
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.mana.ManaField
import net.bestia.zone.world.mana.ManaGround
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.worldevent.persistence.StoredWard
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WardSystemTest {

  private val field = ManaField()
  private val ground = mockk<ManaGround> { every { startDensity(any()) } returns START }
  private val ward = StoredWard(x = CENTRE, y = CENTRE, z = 0, ownerMasterId = 1, capacityMotes = 1_000_000.0)
  private val wards = mockk<Wards>(relaxed = true) { every { all() } returns listOf(ward) }
  private val takedown = mockk<WardTakedown>(relaxed = true)
  private val clock = mockk<BestiaClock> { every { now().absoluteSecond } returns NOW }
  private val worldService = mockk<WorldService> { every { config.voxelSize } returns 1.0 }
  private val world = mockk<World> { every { defer(any()) } answers { firstArg<() -> Unit>().invoke() } }
  private val sut = WardSystem(wards, takedown, field, ground, WardConfig(), clock, worldService)

  @Test
  fun `a ward draws the land around it into its charge, never below Stirring`() {
    sut.update(world, 60f)

    assertTrue(ward.chargeMotes > 0.0)
    assertTrue(densityAt(CENTRE) < START, "the land around the ward grew quieter")
    verify { wards.saveAll(listOf(ward)) }

    repeat(10_000) { sut.update(world, 60f) }
    assertTrue(densityAt(CENTRE) >= 0.35 - 1e-9, "a ward never drains a spot below its floor: ${densityAt(CENTRE)}")
  }

  @Test
  fun `a ward fills up, keeps no more than it holds and marks when it filled`() {
    ward.capacityMotes = 1.0
    val before = totalDelta()

    sut.update(world, 60f)

    assertEquals(1.0, ward.chargeMotes)
    assertEquals(NOW, ward.fullSinceSecond)
    assertEquals(before - 1.0 * ManaField.DELTA_PER_MOTE, totalDelta(), 1e-9)
  }

  @Test
  fun `a ward left full for a Bestia day breaks`() {
    ward.chargeMotes = ward.capacityMotes
    ward.fullSinceSecond = NOW - 86_400

    sut.update(world, 60f)

    verify { takedown.takeDown(world, ward) }
  }

  @Test
  fun `a ward full for less than a day stands`() {
    ward.chargeMotes = ward.capacityMotes
    ward.fullSinceSecond = NOW - 86_000

    sut.update(world, 60f)

    verify(exactly = 0) { takedown.takeDown(any(), any()) }
  }

  private fun densityAt(metres: Long): Double {
    return START + field.deltaOf(ManaField.cellOf(metres.toDouble()), ManaField.cellOf(metres.toDouble()))
  }

  private fun totalDelta(): Double {
    return field.cellsWithin(CENTRE.toDouble(), CENTRE.toDouble(), 400.0).sumOf { field.deltaOf(it.x, it.y) }
  }

  private companion object {
    const val START = 0.72
    const val CENTRE = 8_256L
    const val NOW = 1_000_000L
  }
}
