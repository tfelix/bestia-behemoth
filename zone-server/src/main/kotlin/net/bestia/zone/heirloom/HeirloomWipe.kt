package net.bestia.zone.heirloom

import net.bestia.zone.heirloom.persistence.HeirloomCopyRepository
import net.bestia.zone.world.WorldScopedData
import org.springframework.stereotype.Component

/** The families of a world that is being replaced go with it, and so do the copies of what they lost. */
@Component
class HeirloomWipe(private val copies: HeirloomCopyRepository) : WorldScopedData {

  override fun wipe() {
    copies.deleteAll()
  }
}
