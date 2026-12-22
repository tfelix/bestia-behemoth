package net.bestia.zone.worldboss

import net.bestia.zone.world.WorldScopedData
import net.bestia.zone.worldboss.persistence.StoredWorldBossRepository
import org.springframework.stereotype.Component

/** A new world has new lairs, and its bosses are all alive and well. */
@Component
class WorldBossWipe(
  private val repository: StoredWorldBossRepository,
) : WorldScopedData {

  override fun wipe() {
    repository.deleteAll()
  }
}
