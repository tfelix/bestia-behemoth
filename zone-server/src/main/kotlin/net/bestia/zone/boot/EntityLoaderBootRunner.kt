package net.bestia.zone.boot

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.ecs.core.EcsWorld
import net.bestia.zone.cluster.OwnedCells
import net.bestia.zone.persistence.EntityPersister
import org.springframework.boot.CommandLineRunner
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component
import net.bestia.zone.util.inClassNameOrder

/**
 * Rehydrates persisted world entities (mobs, ground items, ...) into the ECS world at startup.
 *
 * Ordered after the template importers (item/mob/skill defs, order ~100-104) so the entity spawners can
 * re-derive static stats, and before [SocketServerBootRunner] ([org.springframework.core.Ordered.LOWEST_PRECEDENCE])
 * so no client can connect while the world is still being populated. Masters are loaded on login and player
 * bestias by [PlayerBestiaSpawnBootRunner]; both are skipped here (their persisters report `loadsAtStartup = false`).
 */
@Component
@Order(110)
class EntityLoaderBootRunner(
  private val world: EcsWorld,
  foundPersisters: List<EntityPersister>,
  private val ownedCells: OwnedCells,
) : CommandLineRunner {

  private val persisters = foundPersisters.inClassNameOrder()

  override fun run(vararg args: String?) {
    val startupPersisters = persisters.filter { it.loadsAtStartup }
    LOG.info { "Loading persisted entities via ${startupPersisters.size} persister(s)..." }

    val cells = ownedCells.current()
    startupPersisters.forEach { it.load(world, cells) }

    LOG.info { "Finished loading persisted entities; world now holds ${world.entityCount} entities." }
  }

  companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
