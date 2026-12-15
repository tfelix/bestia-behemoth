package net.bestia.zone.boot

import net.bestia.zone.cluster.OwnedCells
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.ecs.core.World
import net.bestia.zone.spellbinding.SpellBindingBook
import net.bestia.zone.spellbinding.GroundBindingCells
import net.bestia.zone.spellbinding.persistence.SpellBindingRepository
import org.springframework.boot.CommandLineRunner
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component

/**
 * Lays every waiting ground Spell Binding back down as its glyph and fills the [SpellBindingBook], items too. A
 * binding has no timer, so it has to outlast a restart. Before the socket opens, so no binder sees a glyph appear late.
 */
@Component
@Order(113)
class SpellBindingBootRunner(
  private val world: World,
  private val repository: SpellBindingRepository,
  private val book: SpellBindingBook,
  private val groundBindings: GroundBindingCells,
  private val ownedCells: OwnedCells,
) : CommandLineRunner {

  override fun run(vararg args: String?) {
    val rows = repository.findAll()
    for (row in rows) {
      row.itemInstanceId?.let { book.add(SpellBindingBook.Entry(row.toBoundSpell(), itemUniqueId = it)) }
    }
    // A binding laid on the ground belongs to the node that owns that ground.
    groundBindings.read(ownedCells.current()).into(world)

    LOG.info { "Restored ${rows.size} spell binding(s)" }
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
