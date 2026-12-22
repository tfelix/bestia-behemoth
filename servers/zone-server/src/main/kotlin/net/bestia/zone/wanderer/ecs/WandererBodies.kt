package net.bestia.zone.wanderer.ecs

import net.bestia.zone.ai.core.state.Blackboard
import net.bestia.zone.ai.core.state.CommonKeys
import net.bestia.zone.ai.ecs.AiAgent
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.Schedule
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.ecs.ActivePlayer
import net.bestia.zone.entity.ecs.WardProtected
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.townsfolk.ecs.TownsfolkResidencySystem
import net.bestia.zone.util.EntityId
import net.bestia.zone.wanderer.Companies
import net.bestia.zone.wanderer.CompanyState
import net.bestia.zone.navigation.route.GroundRoute
import net.bestia.zone.wanderer.WandererCatalogue
import net.bestia.zone.wanderer.WandererConfig
import net.bestia.zone.world.GroundOfThisNode
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.anchor.DistantAnchors
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.worldboss.ecs.WorldBossBodies
import net.bestia.zone.worldevent.EventGround
import org.springframework.stereotype.Component
import kotlin.math.cos
import kotlin.math.roundToLong
import kotlin.math.sin

/**
 * Gives the companies bodies while a player is near, and keeps the bodies where the company is: their AI walks home
 * whenever home moves on along the road.
 */
@Component
class WandererBodies(
  private val catalogue: WandererCatalogue,
  private val companies: Companies,
  private val spawner: WandererSpawner,
  private val ground: EventGround,
  private val ownGround: GroundOfThisNode,
  private val worldService: WorldService,
  private val clock: BestiaClock,
  private val config: WandererConfig,
  private val distant: DistantAnchors = DistantAnchors(),
) : System {
  override val phase = Phase.SPAWN
  override val schedule: Schedule = Schedule.EverySeconds(0.5f)
  override val after = setOf(TownsfolkResidencySystem::class, WorldBossBodies::class)

  override val reads: ComponentClassSet = setOf(ActivePlayer::class, Position::class)
  override val writes: ComponentClassSet =
    setOf(Wanderer::class, WardProtected::class, StatusEffects::class, AiAgent::class)

  private class Body(val entityId: EntityId, val at: Vec3L)

  /** Characters with a body after the last pass. */
  private var embodied: Set<String> = emptySet()

  /** Characters whose body died of something other than a fight. They are back once nobody is near. */
  private val fallen = HashSet<String>()

  /** Characters somebody talks to, and the [elapsed] stamp until which they stay where they are. */
  private val listeningUntil = HashMap<String, Float>()
  private var elapsed = 0f

  /** Has a character stand still for whoever talks to it. Tick thread. */
  fun listen(characterId: String) {
    listeningUntil[characterId] = elapsed + LISTEN_SECONDS
  }

  override fun update(world: World, deltaTime: Float) {
    elapsed += deltaTime
    if (!config.enabled || !worldService.isLoaded) return

    listeningUntil.values.removeIf { it <= elapsed }
    val bodies = bodiesOf(world)
    val elsewhere = ghostsOf(world)
    embodied.filterTo(fallen) { it !in bodies && it !in elsewhere }

    val players = world.query(Position::class, ActivePlayer::class).map { get<Position>().toVec3L() } + distant.positions()
    val stay = HashSet<String>()
    companies.states().forEach { state -> stay += update(world, state, bodies, elsewhere, players) }

    // Of a company this world no longer knows, or one the pass above let go.
    bodies.filterKeys { it !in stay }.values.forEach { world.destroy(it.entityId) }
    embodied = stay
  }

  private fun bodiesOf(world: World): Map<String, Body> {
    val bodies = HashMap<String, Body>()
    world.query(Wanderer::class, Position::class).each { id ->
      bodies[get<Wanderer>().characterId] = Body(id, get<Position>().toVec3L())
    }
    return bodies
  }

  /** Characters whose body a neighbour node simulates, in sight of this one. */
  private fun ghostsOf(world: World): Set<String> {
    val ghosts = HashSet<String>()
    world.queryWithGhosts(Wanderer::class).each { id ->
      if (world.isGhost(id)) ghosts += get<Wanderer>().characterId
    }
    return ghosts
  }

  /** @return the members of the company who have a body on this node after this pass */
  private fun update(
    world: World,
    state: CompanyState,
    bodies: Map<String, Body>,
    elsewhere: Set<String>,
    players: List<Vec3L>,
  ): Set<String> {
    val centre = state.positionAt(clock.now().absoluteSecond)
    val isWatched = players.any { isNear(it, centre.x, centre.y, config.activationRadiusTiles) }
    val stay = HashSet<String>()

    state.company.members.forEachIndexed { index, member ->
      val body = bodies[member]
      if (!isWatched) fallen.remove(member)

      when {
        body != null -> if (keep(world, state, member, body, spotOf(centre, index), players)) stay += member
        isWatched && state.isAbout && member !in fallen && member !in elsewhere -> {
          if (embody(world, state, member, spotOf(centre, index))) stay += member
        }
      }
    }

    return stay
  }

  /** @return false when the body has to go: nobody is near, or the company is far away */
  private fun keep(
    world: World,
    state: CompanyState,
    member: String,
    body: Body,
    spot: GroundRoute.Point,
    players: List<Vec3L>,
  ): Boolean {
    if (players.none { isNear(it, body.at.x, body.at.y, config.activationRadiusTiles) }) return false
    if (!state.isAbout) return true
    // A game master put the company down somewhere else.
    if (!isNear(body.at, spot.x, spot.y, config.activationRadiusTiles)) return false

    val home = if (member in listeningUntil) body.at else standing(spot) ?: return true
    world.get(body.entityId, AiAgent::class)?.memory?.set(CommonKeys.HOME_POSITION, home, Blackboard.PERMANENT)

    return true
  }

  private fun embody(world: World, state: CompanyState, member: String, spot: GroundRoute.Point): Boolean {
    val character = catalogue.character(member) ?: return false
    // Over water or on ground not loaded yet: they appear a few steps on.
    val at = standing(spot) ?: return false
    if (!ownGround.has(at)) return false
    spawner.spawn(world, state.company.id, character, at)

    return true
  }

  /** The first member walks where the company is, the others around them. */
  private fun spotOf(centre: GroundRoute.Point, index: Int): GroundRoute.Point {
    if (index == 0) return centre
    val angle = index * GOLDEN_ANGLE

    return GroundRoute.Point(
      centre.x + (cos(angle) * COMPANY_RADIUS).roundToLong(),
      centre.y + (sin(angle) * COMPANY_RADIUS).roundToLong(),
    )
  }

  private fun standing(spot: GroundRoute.Point): Vec3L? {
    val voxel = worldService.config.voxelSize
    return ground.grounded((spot.x + 0.5) * voxel, (spot.y + 0.5) * voxel)
  }

  private fun isNear(at: Vec3L, x: Long, y: Long, tiles: Long): Boolean {
    val dx = at.x - x
    val dy = at.y - y
    return dx * dx + dy * dy <= tiles * tiles
  }

  private companion object {
    const val LISTEN_SECONDS = 30f
    const val COMPANY_RADIUS = 3.0

    /** Spreads any number of members around the first without two on one spot. */
    const val GOLDEN_ANGLE = 2.399963229728653
  }
}
