package net.bestia.zone.reliquary

import net.bestia.zone.reliquary.persistence.TownReliquaryRepository
import net.bestia.zone.world.WorldScopedData
import org.springframework.stereotype.Component

/** The boxes of a world that is being replaced. Its towns and their artifacts go with it. */
@Component
class ReliquaryWipe(private val boxes: TownReliquaryRepository) : WorldScopedData {

  override fun wipe() {
    boxes.deleteAll()
  }
}
