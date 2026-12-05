package net.bestia.zone.item.mining.deposit

import net.bestia.zone.item.persistence.PersistedOreDepositRepository
import net.bestia.zone.world.WorldScopedData
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component

/** The tidy half: the version columns already keep an old world's tallies from being restored. */
@Component
@Order(2)
class OreDepositWipe(
  private val repository: PersistedOreDepositRepository,
) : WorldScopedData {

  override fun wipe() {
    repository.deleteAll()
  }
}
