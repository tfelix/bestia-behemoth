package net.bestia.zone.spellbinding

import net.bestia.zone.cluster.CellLoader
import net.bestia.zone.persistence.Rehydration
import net.bestia.zone.spellbinding.persistence.SpellBindingRepository
import net.bestia.zone.geometry.CellStore
import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.geometry.CellSet
import org.springframework.stereotype.Component

/** Bindings on the ground leave the book with their cell. Their glyphs are entities and leave with the others. */
@Component
class GroundBindingCells(
  private val book: SpellBindingBook,
  private val ownedCells: OwnedCells,
  private val repository: SpellBindingRepository,
  private val glyphs: SpellBindingGlyphs,
) : CellStore, CellLoader {

  /** Reads the whole table: the rows carry no cell. A cell is loaded rarely enough for that. */
  override fun read(cells: CellSet): Rehydration {
    val laid = repository.findAll().mapNotNull { row ->
      val at = row.position?.takeIf { row.itemInstanceId == null && ownedCells.owns(it, cells) } ?: return@mapNotNull null
      row.toBoundSpell() to at
    }

    return Rehydration { world ->
      laid.forEach { (bound, at) -> book.add(SpellBindingBook.Entry(bound, glyphs.spawn(world, bound, at), at)) }
    }
  }

  override fun unload(cells: CellSet) {
    book.forgetOnGround { ownedCells.owns(it, cells) }
  }
}
