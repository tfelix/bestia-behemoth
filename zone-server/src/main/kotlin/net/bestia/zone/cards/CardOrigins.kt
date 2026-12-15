package net.bestia.zone.cards

import jakarta.annotation.PreDestroy
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.cards.persistence.CardOrigin
import net.bestia.zone.cards.persistence.CardOriginRepository
import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.item.ecs.CopyOrigin
import net.bestia.zone.item.ecs.FreshCopyObserver
import net.bestia.zone.item.ecs.ItemOrigins
import net.bestia.zone.item.ecs.ItemTemplateRegistry
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.WorldService
import org.springframework.stereotype.Service
import java.time.Clock
import java.util.concurrent.ConcurrentHashMap

/**
 * Remembers where each card copy was found. A card later moved to a chain carries this along, so a card from the
 * first days of a world stays one. Kept in memory for the inventory sync, written behind.
 */
@Service
class CardOrigins(
  private val origins: CardOriginRepository,
  private val items: ItemTemplateRegistry,
  private val worldService: WorldService,
  private val asyncJobExecutor: AsyncJobExecutor,
  private val masters: MasterEntityResolver,
  private val clock: Clock = Clock.systemUTC(),
) : FreshCopyObserver, ItemOrigins {

  private val byCopy = ConcurrentHashMap<Long, CopyOrigin>()

  init {
    ItemOrigins.install(this)
  }

  @PreDestroy
  fun uninstall() {
    ItemOrigins.uninstall(this)
  }

  fun restoreAll() {
    byCopy.clear()
    origins.findAll().forEach { byCopy[it.itemInstanceId] = CopyOrigin(it.worldName, it.foundBy, it.foundAt) }
    LOG.info { "Restored ${byCopy.size} card origins" }
  }

  override fun minted(world: World, holder: EntityId, itemId: Long, instanceIds: List<Long>) {
    if (items.templateOf(itemId)?.cardSpecies == null) return

    val origin = CopyOrigin(worldService.record.name, finderName(world, holder), clock.instant())
    instanceIds.forEach { byCopy[it] = origin }
    asyncJobExecutor.submit(JOB_KEY) {
      origins.saveAll(instanceIds.map { CardOrigin(it, origin.worldName, origin.foundBy, origin.foundAt) })
    }
  }

  override fun of(uniqueId: Long): CopyOrigin? {
    return byCopy[uniqueId]
  }

  fun forget(instanceIds: Collection<Long>) {
    instanceIds.forEach { byCopy.remove(it) }
  }

  /** A bestia that picks up a card finds it for its master. */
  private fun finderName(world: World, holder: EntityId): String {
    val master = masters.masterEntityOf(world, holder) ?: return ""

    return world.get(master, Master::class)?.name.orEmpty()
  }

  private companion object {
    private val LOG = KotlinLogging.logger { }
    private const val JOB_KEY = "card-origins"
  }
}
