package net.bestia.zone.questgen.heir

import net.bestia.zone.questgen.persistence.HeirChestOpeningRepository
import net.bestia.zone.world.WorldScopedData
import org.springframework.stereotype.Component

/** The old houses belong to the history of one world, and so do their chests. */
@Component
class HeirWipe(private val openings: HeirChestOpeningRepository) : WorldScopedData {

  override fun wipe() {
    openings.deleteAllInBatch()
  }
}
