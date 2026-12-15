package net.bestia.zone.settlement

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.ecs.core.testWorld
import net.bestia.zone.geometry.CellSet
import net.bestia.zone.geometry.Vec3L
import kotlin.test.Test

class CitySignsTest {

  private val cell = CellSet.Of(setOf(0))
  private val world = testWorld()
  private val here = town(standing = true, sign = HERE)
  private val site = town(standing = false, sign = HERE)
  private val elsewhere = town(standing = true, sign = THERE)

  private val registry = mockk<TownRegistry> { every { all() } returns listOf(here, site, elsewhere) }
  private val towns = mockk<TownService>(relaxed = true)
  private val ownedCells = mockk<OwnedCells> {
    every { owns(HERE, cell) } returns true
    every { owns(THERE, cell) } returns false
  }

  @Test
  fun `a cell gets the signs of the standing towns in it`() {
    CitySigns(registry, towns, ownedCells).read(cell).into(world)

    verify(exactly = 1) { towns.raiseSign(any(), any()) }
    verify { towns.raiseSign(any(), here) }
  }

  private fun town(standing: Boolean, sign: Vec3L): Town {
    return mockk {
      every { isStanding } returns standing
      every { this@mockk.sign } returns sign
    }
  }

  private companion object {
    val HERE = Vec3L(10, 10, 0)
    val THERE = Vec3L(5_000, 10, 0)
  }
}
