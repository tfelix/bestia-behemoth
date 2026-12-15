package net.bestia.zone.boot

import net.bestia.zone.geometry.CellSet
import net.bestia.zone.spellbinding.GroundBindingCells
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.spellbinding.SpellBindingBook
import net.bestia.zone.spellbinding.SpellBindingGlyphs
import net.bestia.zone.spellbinding.persistence.SpellBindingRepository
import net.bestia.zone.spellbinding.persistence.SpellBindingRow
import kotlin.test.Test

class SpellBindingBootRunnerTest {

  private val world = mockk<World>()
  private val repository = mockk<SpellBindingRepository>()
  private val book = mockk<SpellBindingBook>(relaxed = true)
  private val glyphs = mockk<SpellBindingGlyphs> { every { spawn(any(), any(), any()) } returns 1L }
  private val ownedCells = mockk<OwnedCells> {
    every { current() } returns CellSet.All
    every { owns(HERE, CellSet.All) } returns true
    every { owns(THERE, CellSet.All) } returns false
  }
  private val groundBindings = GroundBindingCells(book, ownedCells, repository, glyphs)

  private val runner = SpellBindingBootRunner(world, repository, book, groundBindings, ownedCells)

  @Test
  fun `a binding on the ground is restored only by the node that owns the ground`() {
    every { repository.findAll() } returns listOf(onGround(HERE), onGround(THERE))

    runner.run()

    verify(exactly = 1) { glyphs.spawn(world, any(), HERE) }
    verify(exactly = 0) { glyphs.spawn(world, any(), THERE) }
    verify(exactly = 1) { book.add(any()) }
  }

  @Test
  fun `a binding on an item is restored on every node, the item may come to any of them`() {
    every { repository.findAll() } returns listOf(onItem(77L))

    runner.run()

    verify { book.add(match { it.itemUniqueId == 77L }) }
  }

  private fun onGround(at: Vec3L): SpellBindingRow {
    return mockk {
      every { toBoundSpell() } returns mockk()
      every { position } returns at
      every { itemInstanceId } returns null
    }
  }

  private fun onItem(itemId: Long): SpellBindingRow {
    return mockk {
      every { toBoundSpell() } returns mockk()
      every { position } returns null
      every { itemInstanceId } returns itemId
    }
  }

  private companion object {
    val HERE = Vec3L(10, 10, 0)
    val THERE = Vec3L(5_000, 10, 0)
  }
}
