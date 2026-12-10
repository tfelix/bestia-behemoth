package net.bestia.zone.faction.temple

import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.ai.core.state.Blackboard
import net.bestia.zone.ai.domain.bestia.BestiaDomain
import net.bestia.zone.ai.domain.bestia.WorkArea
import net.bestia.zone.ai.ecs.AiAgent
import net.bestia.zone.bestia.BestiaCatalogue
import net.bestia.zone.economy.CoinPayments
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.GameMetrics.CoinSource
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.identity.ecs.FactionOwned
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.identity.ecs.OrderNpc
import net.bestia.zone.spawn.BestiaEntitySpawner
import net.bestia.zone.util.EntityId
import org.springframework.context.annotation.Lazy
import org.springframework.stereotype.Service
import kotlin.math.cos
import kotlin.math.sin

/**
 * The guards members hire at a temple's priest. They stay until they are killed, so the temple's record counts them,
 * and every boot raises that many again. A guard roams the ground round its temple, see `TempleGuarding` for whom it
 * attacks. Tick thread only.
 */
@Service
class TempleGuards(
  private val temples: TempleRegistry,
  private val bestias: BestiaCatalogue,
  /** `@Lazy`, for the reason `TempleNpcs` gives. */
  @Lazy private val spawner: BestiaEntitySpawner,
  private val coins: CoinPayments,
  private val config: FactionConfig,
) {

  private val standingBySite = HashMap<Long, MutableList<EntityId>>()

  fun capOf(temple: Temple): Int {
    val cap = config.temples.guardBaseCap + temple.defense.level / 2

    return if (temple.citadel) cap * 2 else cap
  }

  fun levelOf(temple: Temple): Int {
    return config.temples.guardBaseLevel + config.temples.guardLevelPerTempleLevel * temple.defense.level
  }

  /** Every guard the temple's record counts. */
  fun raise(world: World, temple: Temple) {
    val standing = standingBySite.getOrPut(temple.siteStructureId) { ArrayList() }
    while (standing.size < temple.guards) {
      standing.add(spawn(world, temple, standing.size))
    }
  }

  /** A member pays for one more guard, who stands at once. */
  fun hire(world: World, memberId: EntityId, siteStructureId: Long): OpError? {
    val temple = temples.of(siteStructureId) ?: return OpError.REQUEST_REFUSED
    if (world.get(memberId, FactionMembership::class)?.faction != temple.faction) {
      return OpError.FACTION_NOT_SWORN
    }
    if (temple.guards >= capOf(temple)) {
      return OpError.TEMPLE_GUARDS_FULL
    }
    val masterId = world.get(memberId, Master::class)?.masterId ?: return OpError.REQUEST_REFUSED
    if (!coins.pay(world, memberId, masterId, config.temples.guardCoins, CoinSource.TEMPLE)) {
      return OpError.TEMPLE_CANNOT_AFFORD_GUARD
    }

    val hired = temple.copy(guards = temple.guards + 1)
    temples.put(hired)
    raise(world, hired)

    return null
  }

  /** A guard who was killed is gone for good: the temple counts one fewer. */
  fun watch(world: World) {
    for ((siteStructureId, standing) in standingBySite) {
      val fallen = standing.count { !world.isAlive(it) || world.has(it, Dead::class) }
      if (fallen == 0) {
        continue
      }
      standing.removeIf { !world.isAlive(it) || world.has(it, Dead::class) }
      val temple = temples.of(siteStructureId) ?: continue
      temples.put(temple.copy(guards = (temple.guards - fallen).coerceAtLeast(0)))
    }
  }

  /** The temple is simulated by another node now. Its guards are not fallen: [watch] must not count them. */
  fun forget(siteStructureId: Long) {
    standingBySite.remove(siteStructureId)
  }

  /** The temple was razed: its guards leave with it. */
  fun dismiss(world: World, siteStructureId: Long) {
    standingBySite.remove(siteStructureId).orEmpty().forEach { if (world.isAlive(it)) world.destroy(it) }
  }

  private fun spawn(world: World, temple: Temple, index: Int): EntityId {
    val roamTiles = config.temples.guardRoamTiles
    val species = if (index % 2 == 0) MELEE_SPECIES else ARCHER_SPECIES

    val id = spawner.spawnMob(
      world,
      bestias.byIdentifier(species).id,
      postAt(temple.at, index),
      persistent = false,
      homePosition = temple.at,
      level = levelOf(temple),
    )
    world.add(id, TempleGuard(temple.siteStructureId))
    world.add(id, OrderNpc)
    world.add(id, FactionOwned(temple.faction))
    world.get(id, AiAgent::class)?.memory?.let { memory ->
      memory.set(BestiaDomain.GUARD_AREA, WorkArea(temple.at, roamTiles), Blackboard.PERMANENT)
      memory.set(BestiaDomain.WANDER_RADIUS, roamTiles, Blackboard.PERMANENT)
    }

    return id
  }

  /** Spread on a ring round the temple, so they do not all start in one spot. */
  private fun postAt(at: Vec3L, index: Int): Vec3L {
    val angle = index * GOLDEN_ANGLE

    return Vec3L(at.x + (START_RING_TILES * cos(angle)).toLong(), at.y + (START_RING_TILES * sin(angle)).toLong(), at.z)
  }

  private companion object {
    /** The guild watchers' species: brass and clockwork serves an Order as well as a guild. */
    const val MELEE_SPECIES = "melee_guardian"
    const val ARCHER_SPECIES = "archer_guardian"

    const val START_RING_TILES = 10.0
    const val GOLDEN_ANGLE = 2.399963
  }
}
