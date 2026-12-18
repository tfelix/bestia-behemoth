package net.bestia.zone.cartography

import net.bestia.zone.cartography.tile.MapWorldKey
import net.bestia.zone.cartography.tile.TileStore
import net.bestia.zone.world.WorldService
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.stereotype.Component
import java.io.File

/**
 * Deletes at boot every kept tile that is not of this world as this build draws it.
 *
 * That is the map of a world that has ended, and the map from before a change to the generator or to how a
 * tile is drawn. Such tiles lie under another [MapWorldKey], so they are never served. They only take disk,
 * and a whole map is a lot of it.
 */
@Component
class StaleMapTiles(
  private val worldService: WorldService,
  private val config: CartographyConfig,
) {

  @EventListener(ApplicationReadyEvent::class)
  fun evict() {
    if (!worldService.isLoaded) return

    TileStore(File(config.cacheDir), MapWorldKey.of(worldService.generated)).evictOtherWorlds()
  }
}
