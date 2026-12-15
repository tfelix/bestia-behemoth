package net.bestia.zone.postal.parcel

import net.bestia.zone.postal.persistence.TownRoadRepository
import net.bestia.zone.world.WorldScopedData
import org.springframework.stereotype.Component

/** A new world has new towns and roads. Apart from [TownRoads], which needs the world this runs before. */
@Component
class TownRoadWipe(
  private val repository: TownRoadRepository,
) : WorldScopedData {

  override fun wipe() {
    repository.deleteAll()
  }
}
