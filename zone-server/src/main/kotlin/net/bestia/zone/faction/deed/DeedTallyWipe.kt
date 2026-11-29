package net.bestia.zone.faction.deed

import net.bestia.zone.faction.persistence.DeedTallyRepository
import net.bestia.zone.world.WorldScopedData
import org.springframework.stereotype.Component

/** The Covenant scores one world. Rank points live on the master and outlast it. */
@Component
class DeedTallyWipe(private val tallies: DeedTallyRepository) : WorldScopedData {

  override fun wipe() {
    tallies.deleteAllInBatch()
  }
}
