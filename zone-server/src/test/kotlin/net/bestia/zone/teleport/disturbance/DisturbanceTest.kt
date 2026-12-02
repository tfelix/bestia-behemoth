package net.bestia.zone.teleport.disturbance

import io.mockk.every
import io.mockk.mockk
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.world.mana.ManaField
import net.bestia.zone.world.mana.ManaField.Cell
import net.bestia.zone.world.mana.ManaFieldRule
import net.bestia.zone.world.mana.ManaTiers
import net.bestia.zone.world.stream.ChunkService
import net.bestia.zone.worldevent.persistence.StoredRift
import net.bestia.zone.worldevent.rift.Rifts
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** The table in the docs' "Spell Potency", section "Against the World". */
class DisturbanceTest {

  /** Calm everywhere but the cell at [STORM], 8 km east of the origin, which sits in a storm. */
  private val ground = object : ManaFieldRule.Ground {
    override fun startDensity(cell: Cell) = if (cell == stormCell) 0.65 else 0.1
    override fun isSanctuary(cell: Cell) = false
  }
  private val tiers = ManaTiers(ManaField(), ground)
  private val openRifts = ArrayList<StoredRift>()
  private val rifts = mockk<Rifts> { every { active() } answers { openRifts.toList() } }
  private val chunks = mockk<ChunkService> { every { config.voxelSize } returns 1.0 }
  private val disturbance = Disturbance(tiers, rifts, chunks)

  @Test
  fun `a calm reach costs ten and five per km`() {
    assertEquals(10, disturbance.between(Vec3L(0, 0, 0), Vec3L(0, 0, 0)))
    assertEquals(50, disturbance.between(Vec3L(0, 0, 0), Vec3L(0, 8000, 0)))
  }

  @Test
  fun `a storm at either end adds forty`() {
    assertEquals(90, disturbance.between(Vec3L(0, 0, 0), STORM))
    assertEquals(90, disturbance.between(STORM, Vec3L(0, 0, 0)))
  }

  @Test
  fun `an open rift near either end adds sixty, a knot does not`() {
    openRifts += StoredRift(x = 500.0, y = 8000.0, phase = StoredRift.Phase.KNOT)
    assertEquals(50, disturbance.between(Vec3L(0, 0, 0), Vec3L(0, 8000, 0)))

    openRifts += StoredRift(x = 900.0, y = 8000.0, phase = StoredRift.Phase.OPEN)
    assertEquals(110, disturbance.between(Vec3L(0, 0, 0), Vec3L(0, 8000, 0)))

    openRifts.clear()
    openRifts += StoredRift(x = 1100.0, y = 8000.0, phase = StoredRift.Phase.OPEN)
    assertEquals(50, disturbance.between(Vec3L(0, 0, 0), Vec3L(0, 8000, 0)))
  }

  private companion object {
    val STORM = Vec3L(8000, 0, 0)
    val stormCell = Cell(ManaField.cellOf(8000.0), ManaField.cellOf(0.0))
  }
}
