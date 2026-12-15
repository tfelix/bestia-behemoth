package net.bestia.zone.cards.dealer

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.bestia.BestiaCatalogue
import net.bestia.zone.cards.CardsConfig
import net.bestia.zone.cluster.CellLoader
import net.bestia.zone.cluster.WorldCells
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.geometry.CellSet
import net.bestia.zone.geometry.CellStore
import net.bestia.zone.persistence.Rehydration
import net.bestia.zone.script.ecs.ScriptComponent
import net.bestia.zone.spawn.BestiaEntitySpawner
import net.bestia.zone.util.EntityId
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration
import java.time.Instant

/**
 * The card dealers. They are not stored: every boot raises them again. Nobody may harm one, but one who dies anyway,
 * of the cold say, comes back after [CardsConfig.Dealer.returnMinutes], like a temple's people. Tick thread only.
 */
@Service
class CardDealers(
  private val towns: CardDealerTowns,
  private val bestias: BestiaCatalogue,
  /** `@Lazy`, because the spawner reaches the skills through the AI, as in `TempleNpcs`. */
  @Lazy private val spawner: BestiaEntitySpawner,
  private val config: CardsConfig,
  private val cells: WorldCells,
  private val clock: Clock = Clock.systemUTC(),
) : CellLoader, CellStore {

  /** Who stands at one stand now, or when a fallen one comes back. */
  private class Post(val stand: CardDealerTowns.Stand, var entityId: EntityId?, var backAt: Instant? = null)

  private val posts = ArrayList<Post>()

  /** Boot only: raises the dealers who stand [within] the cells this node owns. */
  fun raiseAll(world: World, within: CellSet) {
    posts.clear()
    read(within).into(world)
  }

  /** The stands come from the world, not the database: nothing is read ahead. */
  override fun read(cells: CellSet): Rehydration {
    return Rehydration { world -> raise(world, cells) }
  }

  /** The dealers left with the cell. They have not fallen, so [watch] must not call them back. */
  override fun unload(cells: CellSet) {
    posts.removeIf { this.cells.of(it.stand.at) in cells }
  }

  private fun raise(world: World, within: CellSet) {
    val raised = towns.stands().filter { cells.of(it.at) in within }.map { Post(it, spawn(world, it)) }
    posts.addAll(raised)
    LOG.info { "Raised card dealers in settlements ${raised.map { it.stand.settlementIndex }}" }
  }

  /** Marks who fell, and calls back those whose time is up. */
  fun watch(world: World) {
    val now = clock.instant()

    for (post in posts) {
      val standing = post.entityId
      if (standing != null && (!world.isAlive(standing) || world.has(standing, Dead::class))) {
        post.entityId = null
        post.backAt = now.plus(Duration.ofMinutes(config.dealer.returnMinutes))
      }
      if (post.backAt?.isAfter(now) == false) {
        post.entityId = spawn(world, post.stand)
        post.backAt = null
      }
    }
  }

  private fun spawn(world: World, stand: CardDealerTowns.Stand): EntityId {
    val id = spawner.spawnMob(world, bestias.byIdentifier(SPECIES).id, stand.at, persistent = false)
    world.add(id, CardDealer(stand.settlementIndex))
    world.add(id, ScriptComponent(checkNotNull(CardDealerCounter::class.simpleName)))

    return id
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
    const val SPECIES = "card_dealer"
  }
}
