package net.bestia.zone.worldboss.ecs

import net.bestia.zone.ai.domain.bestia.BestiaDomain
import net.bestia.zone.ai.ecs.AiAgent
import net.bestia.zone.battle.ecs.damage.TakenDamage
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.battle.ecs.status.InCombat
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.Schedule
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.ecs.PlayerOwnership
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.navigation.route.GroundRoute.Point
import net.bestia.zone.spawn.ecs.SpawnerSystem
import net.bestia.zone.util.EntityId
import net.bestia.zone.world.GroundOfThisNode
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.anchor.AnchorPositions
import net.bestia.zone.world.anchor.DistantAnchors
import net.bestia.zone.world.anchor.SimulationAnchor
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.worldboss.WorldBossConfig
import net.bestia.zone.worldboss.WorldBossState
import net.bestia.zone.worldboss.WorldBosses
import net.bestia.zone.worldboss.agenda.BossActivity
import net.bestia.zone.worldboss.agenda.BossTerritory
import org.springframework.stereotype.Component
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Gives a world boss a body while a player is near, and lets it do there what its agenda says. A fight stops the
 * agenda and keeps the body, and what the body suffers is written back to the agenda.
 */
@Component
class WorldBossBodies(
  private val bosses: WorldBosses,
  private val spawner: WorldBossSpawner,
  private val conduct: WorldBossConduct,
  private val territory: BossTerritory,
  private val ownGround: GroundOfThisNode,
  private val worldService: WorldService,
  private val clock: BestiaClock,
  private val config: WorldBossConfig,
  private val distant: DistantAnchors = DistantAnchors(),
) : System {
  override val phase = Phase.SPAWN
  override val schedule: Schedule = Schedule.EverySeconds(0.5f)
  override val after = setOf(SpawnerSystem::class)

  override val reads: ComponentClassSet =
    setOf(SimulationAnchor::class, Position::class, InCombat::class, TakenDamage::class) + PlayerOwnership.READS
  override val writes: ComponentClassSet =
    setOf(WorldBossBody::class, AiAgent::class, Health::class) + WorldBossSpawner.WRITES

  private class Body(val entityId: EntityId, val at: Vec3L, val health: Health, val agent: AiAgent) {

    val healthShare: Double
      get() {
        return health.current.toDouble() / health.max
      }
  }

  private var elapsed = 0f

  /** Bodies with no player near, and the [elapsed] stamp at which that began. */
  private val unwatchedSince = HashMap<EntityId, Float>()

  /** The [elapsed] stamp at which a boss's health was last written down. */
  private val healthNotedAt = HashMap<Long, Float>()

  override fun update(world: World, deltaTime: Float) {
    elapsed += deltaTime
    if (!worldService.isLoaded) return

    val now = clock.now().absoluteSecond
    val players = AnchorPositions.of(world, distant)
    val bodies = bodiesOf(world)
    val elsewhere = ghostsOf(world)
    unwatchedSince.keys.retainAll(bodies.values.mapTo(HashSet()) { it.entityId })

    for (state in bosses.states()) {
      val body = bodies.remove(state.id)
      when {
        !state.isAbout -> body?.let { world.destroy(it.entityId) }
        body != null -> keep(world, state, body, players, now)
        state.id !in elsewhere -> embody(world, state, players, now)
      }
    }

    // Of a boss this world does not know.
    bodies.values.forEach { world.destroy(it.entityId) }
  }

  private fun bodiesOf(world: World): HashMap<Long, Body> {
    val bodies = HashMap<Long, Body>()
    world.query(WorldBossBody::class, Position::class, Health::class, AiAgent::class).each { id ->
      bodies[get<WorldBossBody>().bossId] = Body(id, get<Position>().toVec3L(), get<Health>(), get<AiAgent>())
    }
    return bodies
  }

  /** Bosses whose body a neighbour node simulates, in sight of this one. */
  private fun ghostsOf(world: World): Set<Long> {
    val ghosts = HashSet<Long>()
    world.queryWithGhosts(WorldBossBody::class).each { id ->
      if (world.isGhost(id)) ghosts += get<WorldBossBody>().bossId
    }
    return ghosts
  }

  private fun embody(world: World, state: WorldBossState, players: List<Vec3L>, now: Long) {
    val spot = state.positionAt(now)
    if (players.none { isNear(it, spot) }) return
    // Over water it appears a few steps on.
    val at = territory.standingAt(spot)?.takeIf(ownGround::has) ?: return

    spawner.spawn(world, state, at, state.healthAt(now))
  }

  private fun keep(world: World, state: WorldBossState, body: Body, players: List<Vec3L>, now: Long) {
    val fights = follow(world, state, body, now)
    val isWatched = players.any { isNear(it, Point(body.at.x, body.at.y)) }
    val isLost = !isNear(body.at, state.positionAt(now))

    if (fights || state.heldSince != null || (isWatched && !isLost)) {
      unwatchedSince.remove(body.entityId)
    } else {
      val since = unwatchedSince.getOrPut(body.entityId) { elapsed }
      if (isLost || elapsed - since >= SpawnerSystem.UNLOAD_DELAY_SECONDS) unload(world, state, body, now)
    }
  }

  /** @return whether it fights players right now */
  private fun follow(world: World, state: WorldBossState, body: Body, now: Long): Boolean {
    val share = body.healthShare
    if (body.agent.memory.get(BestiaDomain.BREAKING_OFF) == true) {
      if (state.activity != BossActivity.RETURN || state.heldSince != null) {
        bosses.change(state.id) { it.hurt(share, now).returning(now) }
      }
      return false
    }

    val fights = isFightingPlayers(world, body)
    if (fights) {
      if (state.heldUntil - now < HOLD_SECONDS / 2) bosses.change(state.id) { it.held(share, now, HOLD_SECONDS) }
    } else {
      agreeOnHealth(world, state, body, now)
    }
    conduct.steer(state, body.agent.memory, body.at, now)

    return fights
  }

  /** The body shows the wounds closing while it rests; whatever else happened to it is written down. */
  private fun agreeOnHealth(world: World, state: WorldBossState, body: Body, now: Long) {
    val known = state.healthAt(now)
    val share = body.healthShare
    val isDueToNote = elapsed - (healthNotedAt[state.id] ?: Float.NEGATIVE_INFINITY) >= NOTE_HEALTH_SECONDS

    if (abs(share - known) > NOTICEABLE) {
      if (isDueToNote) noteHealth(state, share, now)
    } else if (share < known && state.isRestingAt(now) && !world.has(body.entityId, InCombat::class)) {
      body.health.current = (known * body.health.max).roundToInt()
    }
  }

  private fun noteHealth(state: WorldBossState, share: Double, now: Long) {
    healthNotedAt[state.id] = elapsed
    bosses.change(state.id) { it.hurt(share, now) }
  }

  private fun isFightingPlayers(world: World, body: Body): Boolean {
    val target = body.agent.memory.get(BestiaDomain.TARGET_ID)
    val isAfterPlayer = target != null && PlayerOwnership.isPlayerOwned(world, target) &&
      body.agent.currentGoal?.name in KILL_GOALS

    // One shot at from out of its sight has no target yet.
    val isHitByPlayer = world.has(body.entityId, InCombat::class) &&
      world.get(body.entityId, TakenDamage::class)?.topAccount(world) != null

    return isAfterPlayer || isHitByPlayer
  }

  private fun unload(world: World, state: WorldBossState, body: Body, now: Long) {
    if (abs(body.healthShare - state.healthAt(now)) > ROUNDING) noteHealth(state, body.healthShare, now)
    unwatchedSince.remove(body.entityId)
    world.destroy(body.entityId)
  }

  private fun isNear(at: Vec3L, spot: Point): Boolean {
    val dx = at.x - spot.x
    val dy = at.y - spot.y
    val reach = config.activationRadiusTiles

    return dx * dx + dy * dy <= reach * reach
  }

  companion object {
    /** In Bestia seconds, half a real minute. Long enough to outlast the pauses of a fight. */
    const val HOLD_SECONDS = 90L

    private const val NOTE_HEALTH_SECONDS = 5f

    /** Shares of its health. */
    private const val NOTICEABLE = 0.01
    private const val ROUNDING = 0.0001

    private val KILL_GOALS = setOf(BestiaDomain.Goals.KILL_ENEMY.name, BestiaDomain.Goals.KILL_ATTACKER.name)
  }
}
