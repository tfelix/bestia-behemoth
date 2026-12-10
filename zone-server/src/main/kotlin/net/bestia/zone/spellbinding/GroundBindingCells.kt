package net.bestia.zone.spellbinding

import net.bestia.zone.geometry.CellStore
import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.geometry.CellSet
import org.springframework.stereotype.Component

/** Bindings on the ground leave the book with their cell. Their glyphs are entities and leave with the others. */
@Component
class GroundBindingCells(
  private val book: SpellBindingBook,
  private val ownedCells: OwnedCells,
) : CellStore {

  override fun unload(cells: CellSet) {
    book.forgetOnGround { ownedCells.owns(it, cells) }
  }
}
