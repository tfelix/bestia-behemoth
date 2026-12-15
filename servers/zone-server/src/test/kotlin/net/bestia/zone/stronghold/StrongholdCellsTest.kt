package net.bestia.zone.stronghold

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import net.bestia.zone.ecs.core.testWorld
import net.bestia.worldgen.stronghold.EmpyriteSeed
import net.bestia.zone.geometry.CellSet
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StrongholdCellsTest {

  private val cell = CellSet.Of(setOf(0))
  private val world = testWorld()

  private val free = seed(rank = 1)
  private val held = seed(rank = 2)
  private val elsewhere = seed(rank = 3)

  private val seeds = mockk<EmpyriteSeedRegistry> { every { awake() } returns listOf(free, held, elsewhere) }
  private val strongholds = mockk<StrongholdRegistry> {
    every { on(1) } returns null
    every { on(2) } returns mockk()
  }
  private val spots = mockk<SeedSpots> {
    every { standsIn(free, cell) } returns true
    every { standsIn(held, cell) } returns true
    every { standsIn(elsewhere, cell) } returns false
  }
  private val sprouts = mockk<EmpyriteSeedSprouts>(relaxed = true)
  private val empyrites = mockk<Empyrites>(relaxed = true)
  private val stewards = mockk<Stewards>(relaxed = true)
  private val watchers = mockk<Watchers>(relaxed = true)

  private val sut = StrongholdCells(seeds, strongholds, spots, sprouts, empyrites, stewards, watchers)

  @Test
  fun `a loaded cell gets a sprout on its free seed and the Strongholds on its held ones`() {
    val isHere = slot<(Stronghold) -> Boolean>()
    every { empyrites.raiseAll(world, capture(isHere)) } returns Unit

    sut.read(cell).into(world)

    verify(exactly = 1) { sprouts.raise(world, any()) }
    verify { sprouts.raise(world, free) }
    assertTrue(isHere.captured(stronghold(rank = 2)))
    assertFalse(isHere.captured(stronghold(rank = 3)))
    verify { stewards.raiseAll(world, any()) }
    verify { watchers.raiseAll(world, any()) }
  }

  @Test
  fun `an unloaded cell leaves nothing that points at its sprouts and watchers`() {
    sut.unload(cell)

    for (rank in listOf(1, 2)) {
      verify { sprouts.forget(rank) }
      verify { watchers.forget(rank) }
    }
    verify(exactly = 0) { watchers.forget(3) }
    // Not dismissed: that would destroy the watchers and tell the guild.
    verify(exactly = 0) { watchers.dismissAll(any(), any()) }
  }

  private fun seed(rank: Int): EmpyriteSeed {
    return mockk { every { this@mockk.rank } returns rank }
  }

  private fun stronghold(rank: Int): Stronghold {
    return mockk { every { this@mockk.rank } returns rank }
  }
}
