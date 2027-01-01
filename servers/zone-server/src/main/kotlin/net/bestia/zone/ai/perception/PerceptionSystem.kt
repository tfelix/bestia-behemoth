package net.bestia.zone.ai.perception

import net.bestia.zone.util.EntityId
import net.bestia.zone.battle.ecs.status.Taunted
import net.bestia.zone.ai.core.state.CommonKeys
import net.bestia.zone.ai.domain.bestia.BestiaDomain
import net.bestia.zone.ai.domain.bestia.WorkArea
import net.bestia.zone.ai.ecs.AiAgent
import net.bestia.zone.ai.ecs.AiDetailSystem
import net.bestia.zone.ai.ecs.AiThrottle
import net.bestia.zone.ai.ecs.AiTurns
import net.bestia.zone.ai.ecs.LeashSystem
import net.bestia.zone.ai.profile.AiProfileRegistry
import net.bestia.zone.aoi.AoiLayer
import net.bestia.zone.aoi.EntityAOIService
import net.bestia.zone.battle.status.scripts.Blind
import net.bestia.zone.config.WorldRulesConfig
import net.bestia.zone.battle.damage.DamageGate
import net.bestia.zone.battle.ecs.damage.TakenDamage
import net.bestia.zone.battle.status.FarNoticed
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.ecs.level.Level
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.battle.ecs.status.Nature
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.Schedule
import net.bestia.zone.ecs.core.TickBuckets
import net.bestia.zone.ecs.core.System as EcsSystem
import net.bestia.zone.ecs.core.World
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.world.time.BestiaClock
import net.bestia.zone.world.time.BestiaDateTime
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.entity.ecs.EntityVisual
import net.bestia.zone.entity.ecs.VisualKind
import net.bestia.zone.entity.ecs.WardProtected
import net.bestia.zone.identity.ecs.FactionOwned
import net.bestia.zone.identity.ecs.GuildOwned
import net.bestia.zone.weather.WeatherSight
import org.springframework.stereotype.Component as SpringComponent
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * First stage of the AI pipeline, and the **only** writer of the domain's observation keys: own position
 * and health, whether a hostile is in sight, who the current target is, whether this bestia has just
 * been attacked, and what time of day the world says it is.
 *
 * That exclusivity is the point. Actions may *simulate* changes to these keys during planning — a walk
 * action has to be able to imagine arriving — but nothing except this system may write one back to live
 * memory, so an agent's beliefs about the world always come from having looked at it. See
 * `StateKey.observed`, which makes the rule mechanical rather than a convention.
 *
 * Each agent perceives every half second at full detail, on a tick of its own; see `AiThrottle`.
 */
@SpringComponent
class PerceptionSystem(
  private val profileRegistry: AiProfileRegistry,
  private val aoiService: EntityAOIService,
  private val clock: BestiaClock,
  private val throttle: AiThrottle,
  private val zoneConfig: WorldRulesConfig,
  private val farNoticed: FarNoticed,
  private val orderGuarding: OrderGuarding? = null,
  private val weatherSight: WeatherSight? = null,
  private val turns: AiTurns = AiTurns(),
) : EcsSystem {
  override val phase = Phase.AI
  override val after = setOf(AiDetailSystem::class, LeashSystem::class)

  /** Every tick, but each agent only on its own bucket: the work is spread out rather than all in one tick. */
  override val schedule: Schedule = Schedule.EveryTick

  override val reads: ComponentClassSet = setOf(
    Position::class,
    Health::class,
    TakenDamage::class,
    StatusEffects::class,
    Taunted::class,
    Level::class,
    EntityVisual::class,
    Nature::class,
    WardProtected::class,
  ) + Hostility.READS + DamageGate.READS + NoticeRange.READS + orderGuarding?.reads.orEmpty()

  /**
   * `AiAgent` is declared as written, not read: this system mutates the agent's blackboard on every
   * sweep. Getting that wrong is what previously let the scheduler put perception, think and act in one
   * wave — mutually non-conflicting by declaration — so the pipeline ordering they depend on held only
   * because a single wave happens to run in registration order.
   */
  override val writes: ComponentClassSet = setOf(AiAgent::class)

  override fun update(world: World, deltaTime: Float) {
    // Read at most once per sweep and only when there is somebody to tell, rather than hoisted out of the
    // query: the world calendar is anchored to the persisted world row, so asking the clock before the world
    // has finished loading throws — and a zone with no AI in it has no reason to ask at all.
    var time: BestiaDateTime? = null

    // Half a second at full detail; a lower tier waits a multiple of that. See AiThrottle.
    val period = zoneConfig.tickRate / 2L

    turns.query(world).each { id ->
      val agent = get<AiAgent>()
      if (world.tickCount < agent.nextPerceptionTick) return@each

      val agentPeriod = period * throttle.factorOf(agent)
      agent.nextPerceptionTick = TickBuckets.nextDue(world.tickCount, id, agentPeriod)
      if (!TickBuckets.isDue(world.tickCount, id, agentPeriod)) return@each

      val position = world.get(id, Position::class) ?: return@each
      val profile = profileRegistry.get(agent.profileId) ?: return@each
      val selfPos = position.toVec3L()
      val memory = agent.memory
      val now = time ?: clock.now().also { time = it }

      memory.set(CommonKeys.POSITION, selfPos)
      memory.set(CommonKeys.HEALTH_PCT, healthPct(world, id))
      memory.set(CommonKeys.IS_NIGHT, now.isNight)
      memory.set(CommonKeys.MINUTE_OF_DAY, now.minuteOfDay)
      memory.set(CommonKeys.DAY_INDEX, now.absoluteDay.toLong())

      // Being off duty is what "has not slept it out yet" means, and clearing the belief here is what lets
      // the sleep goal become unsatisfied again at every dusk — the reason a rested animal still goes to bed
      // when its night comes round. Asked of the agent rather than its profile because a night watchman
      // rests through exactly the hours a diurnal animal is awake.
      if (agent.restingWindow.isRestingAt(now.minuteOfDay, now.isNight)) {
        memory.remove(CommonKeys.RESTED)
      }

      // A guard picks no fight outside its area. Whoever hits it is chased wherever they stand, or an archer could
      // wear it down from beyond the edge; ReturnToMiddle brings it back afterwards.
      val guardArea = memory.get(BestiaDomain.GUARD_AREA)
      val sightRadius = sightRadiusOf(world, id, selfPos, profile.perception.sightRadius)
      val lastTarget = memory.get(CommonKeys.TARGET_ID)
      val breaksOff = memory.get(BestiaDomain.BREAKING_OFF) == true
      val nearestHostile = if (breaksOff) null else nearestHostile(world, id, selfPos, sightRadius, guardArea, lastTarget)
      val attacker = if (breaksOff) null else recentAttacker(world, id, selfPos, profile.perception.aggroMemoryMs, lastTarget)

      // Retaliation outranks opportunistic aggression: whoever is actually hitting us is the target,
      // even if something else is closer. `TakenDamage` already records this for experience attribution,
      // so retaliation needs no new bookkeeping — it just needed someone to read it, which is why the
      // aggro key existed but was never set by anything.
      // A taunt outranks both: a provoked creature fights the one who provoked it.
      val taunter = world.get(id, Taunted::class)?.byEntityId?.takeIf { !breaksOff && world.isAlive(it) }
      val allyAttacker = if (taunter == null && attacker == null && memory.get(BestiaDomain.HELPS_ALLIES) == true) {
        allyAttacker(world, id, selfPos, sightRadius, profile.perception.aggroMemoryMs, lastTarget)
      } else {
        null
      }
      val hunts = !breaksOff && memory.get(BestiaDomain.HUNTS_PREY) == true
      val foe = taunter ?: attacker ?: allyAttacker ?: nearestHostile
      val target = foe ?: if (hunts) nearestPrey(world, id, selfPos, lastTarget) else null

      // A provoked creature fights back even if it was never hit and its kind never picks a fight.
      memory.set(CommonKeys.IS_AGGRO, attacker != null || taunter != null)
      memory.set(CommonKeys.ENEMY_IN_SIGHT, target != null)
      memory.set(BestiaDomain.ALLY_ATTACKED, allyAttacker != null)

      if (target != null) {
        val targetPos = world.get(target, Position::class)?.toVec3L() ?: selfPos
        memory.set(CommonKeys.TARGET_ID, target)
        memory.set(CommonKeys.TARGET_POSITION, targetPos)
        val levelLead = levelLead(world, id, target)
        if (levelLead != null) memory.set(CommonKeys.TARGET_LEVEL_LEAD, levelLead) else memory.remove(CommonKeys.TARGET_LEVEL_LEAD)
        // Something is alive in front of it, so whatever it killed last is not the question any more. A kill
        // goal asks for `TARGET_DEAD` and the planner skips a goal whose desired state already holds, so a
        // belief carried over from the previous kill is an agent that stands and takes the beating.
        memory.remove(CommonKeys.TARGET_DEAD)
        memory.remove(BestiaDomain.BACK_IN_MIDDLE)
      } else {
        memory.remove(CommonKeys.TARGET_ID)
        memory.remove(CommonKeys.TARGET_POSITION)
        memory.remove(CommonKeys.TARGET_LEVEL_LEAD)
      }

      // Unblocks planning. Until this is set the think stage leaves the agent alone, so nothing is ever
      // planned from a memory that has no observations in it at all.
      agent.hasPerceived = true
    }
  }

  /** How far [self] sees right now, with the weather where it stands. Null for what has no AI. */
  internal fun sightRadiusOf(world: World, self: EntityId): Int? {
    val profile = world.get(self, AiAgent::class)?.let { profileRegistry.get(it.profileId) } ?: return null
    val at = world.get(self, Position::class)?.toVec3L() ?: return null

    return sightRadiusOf(world, self, at, profile.perception.sightRadius)
  }

  private fun sightRadiusOf(world: World, self: Long, selfPos: Vec3L, sightRadius: Int): Int {
    val blind = world.get(self, StatusEffects::class)?.hasEffect(StatusEffectId.BLIND.id) ?: false
    if (blind) return minOf(sightRadius, Blind.SIGHT_RADIUS)

    return weatheredSightRadius(world, self, selfPos, sightRadius)
  }

  /** The weather never takes sight below what Blind leaves. */
  private fun weatheredSightRadius(world: World, self: Long, selfPos: Vec3L, sightRadius: Int): Int {
    val speciesId = world.get(self, EntityVisual::class)?.takeIf { it.kind == VisualKind.BESTIA }?.id
    val share = weatherSight?.sightShareAt(selfPos, speciesId) ?: return sightRadius
    val floor = minOf(sightRadius, Blind.SIGHT_RADIUS)

    return (sightRadius * share).roundToInt().coerceIn(floor, sightRadius)
  }

  /** Nearest [Hostility.isHostile] candidate within [sightRadius], or for a guard the nearest intruder in its area. */
  private fun nearestHostile(
    world: World,
    self: Long,
    selfPos: Vec3L,
    sightRadius: Int,
    guardArea: WorkArea?,
    lastTarget: Long?,
  ): Long? {
    val isFoe: (World, Long, Long) -> Boolean = if (guardArea == null) {
      Hostility::isHostile
    } else {
      { w, guard, candidate -> Hostility.isIntruder(w, guard, candidate, orderGuarding) }
    }
    // Dynamic only: a mob in a dense wood is inside the sight radius of hundreds of trees and has
    // nothing to think about any of them.
    val sightSize = sightRadius.toLong() * 2
    val choice = TargetChoice(lastTarget)

    aoiService.forEachInCube(selfPos, sightSize, AoiLayer.DYNAMIC_ONLY) { candidate, _, _, _ ->
      if (candidate == self || !isFoe(world, self, candidate) || isOutOfReach(world, self, candidate)) {
        return@forEachInCube
      }

      val pos = world.get(candidate, Position::class)?.toVec3L() ?: return@forEachInCube
      if (guardArea != null && !guardArea.contains(pos)) return@forEachInCube
      if (!NoticeRange.notices(world, self, candidate, selfPos, pos, sightRadius)) return@forEachInCube
      choice.offer(candidate, selfPos.distance(pos))
    }
    // A guard keeps to its area, whatever it smells.
    if (guardArea == null) offerFarNoticed(world, self, selfPos, sightRadius, choice)

    return choice.pick()
  }

  /** The nearest wild bestia a hunter may take: no boss, and nobody's guard. */
  private fun nearestPrey(world: World, self: Long, selfPos: Vec3L, lastTarget: Long?): Long? {
    val choice = TargetChoice(lastTarget)

    aoiService.forEachInCube(selfPos, PREY_SIGHT_RADIUS * 2, AoiLayer.DYNAMIC_ONLY) { candidate, _, _, _ ->
      if (candidate == self || !isPrey(world, candidate) || isOutOfReach(world, self, candidate)) return@forEachInCube

      val distance = world.get(candidate, Position::class)?.toVec3L()?.distance(selfPos) ?: return@forEachInCube
      choice.offer(candidate, distance)
    }

    return choice.pick()
  }

  private fun isPrey(world: World, candidate: Long): Boolean {
    if (world.get(candidate, EntityVisual::class)?.kind != VisualKind.BESTIA) return false
    if (world.get(candidate, Nature::class)?.boss != false || !Hostility.isUntamed(world, candidate)) return false

    return !world.has(candidate, GuildOwned::class) && !world.has(candidate, FactionOwned::class) &&
      !world.has(candidate, WardProtected::class)
  }

  /** The wearers of Stench, whom the wild smell from twice as far as they see. */
  private fun offerFarNoticed(world: World, self: Long, selfPos: Vec3L, sightRadius: Int, choice: TargetChoice) {
    if (!Hostility.isUntamed(world, self)) return

    farNoticed.wearers.forEach { wearer ->
      val pos = world.get(wearer, Position::class)?.toVec3L() ?: return@forEach
      val axisDistance = maxOf(abs(pos.x - selfPos.x), abs(pos.y - selfPos.y), abs(pos.z - selfPos.z))
      val reach = sightRadius * STENCH_REACH_FACTOR
      val smelled = axisDistance <= reach && Hostility.isHostile(world, self, wearer) &&
        !isOutOfReach(world, self, wearer) && NoticeRange.notices(world, self, wearer, selfPos, pos, reach)

      if (smelled) choice.offer(wearer, selfPos.distance(pos))
    }
  }

  /**
   * Whoever damaged this entity within [aggroMemoryMs], if they are still alive.
   *
   * The window is the archetype's rather than a constant: it is far shorter than `TakenDamage`'s own
   * five-minute retention, which exists for loot attribution rather than for holding a grudge, and how long
   * a grudge lasts is exactly the difference between a creature that snaps back and one that hunts you down.
   *
   * Of several attackers it stays on [lastTarget] rather than turning to each new blow, see [TargetChoice].
   */
  private fun recentAttacker(world: World, self: Long, selfPos: Vec3L, aggroMemoryMs: Long, lastTarget: Long?): Long? {
    val taken = world.get(self, TakenDamage::class) ?: return null
    val latest = taken.mostRecentAttacker(aggroMemoryMs) ?: return null
    val choice = TargetChoice(lastTarget)

    setOfNotNull(latest, lastTarget?.takeIf { it in taken.attackersWithin(aggroMemoryMs) }).forEach { attacker ->
      if (!world.isAlive(attacker) || isOutOfReach(world, self, attacker)) return@forEach
      val distance = world.get(attacker, Position::class)?.toVec3L()?.distance(selfPos) ?: Long.MAX_VALUE
      choice.offer(attacker, distance)
    }

    return choice.pick()
  }

  /**
   * The nearest of those hurting this owned bestia's master or its master's other bestias in sight. The fight is in
   * sight, so the attacker may stand as far again: an archer shooting at its master is not out of the fight.
   */
  private fun allyAttacker(
    world: World,
    self: Long,
    selfPos: Vec3L,
    sightRadius: Int,
    aggroMemoryMs: Long,
    lastTarget: Long?,
  ): Long? {
    val masterId = world.get(self, OwnedBestia::class)?.masterId ?: return null
    val reach = sightRadius * 2L
    val choice = TargetChoice(lastTarget)

    aoiService.forEachInCube(selfPos, sightRadius * 2L, AoiLayer.DYNAMIC_ONLY) { ally, _, _, _ ->
      if (ally == self || !isOnSideOf(world, masterId, ally)) return@forEachInCube
      val attacker = world.get(ally, TakenDamage::class)?.mostRecentAttacker(aggroMemoryMs) ?: return@forEachInCube
      if (!world.isAlive(attacker) || isOnSideOf(world, masterId, attacker) || isOutOfReach(world, self, attacker)) {
        return@forEachInCube
      }

      val distance = world.get(attacker, Position::class)?.toVec3L()?.distance(selfPos) ?: return@forEachInCube
      if (distance <= reach) choice.offer(attacker, distance)
    }

    return choice.pick()
  }

  private fun isOnSideOf(world: World, masterId: Long, id: Long): Boolean {
    return world.get(id, Master::class)?.masterId == masterId || world.get(id, OwnedBestia::class)?.masterId == masterId
  }

  /**
   * A player bestia defending its owner sees every master as hostile. Inside a ward it could hurt none of them, and
   * a target it could never hit would have it replan forever.
   */
  private fun isOutOfReach(world: World, self: Long, candidate: Long): Boolean {
    return isFeigningDeath(world, candidate) ||
        DamageGate.verdict(world, self, candidate) != DamageGate.Verdict.ADMITTED
  }

  /**
   * Someone playing dead or hiding is not seen and not remembered - dropping them from `recentAttacker` too is
   * what makes the skill an escape rather than a pause, since a grudge outlives being out of sight.
   */
  private fun isFeigningDeath(world: World, entityId: Long): Boolean {
    val effects = world.get(entityId, StatusEffects::class) ?: return false

    return effects.hasEffect(StatusEffectId.PLAY_DEAD.id) || effects.isConcealed()
  }

  private fun levelLead(world: World, self: Long, target: Long): Int? {
    val ownLevel = world.get(self, Level::class)?.level ?: return null
    val targetLevel = world.get(target, Level::class)?.level ?: return null

    return targetLevel - ownLevel
  }

  private fun healthPct(world: World, entityId: Long): Int {
    val health = world.get(entityId, Health::class) ?: return 100
    if (health.max <= 0) return 0
    return (health.current * 100 / health.max).coerceIn(0, 100)
  }

  /**
   * The nearest of those offered, but [lastTarget] while nobody is clearly nearer: a creature between two foes would
   * otherwise turn from one to the other, and plan anew, with every step they take.
   */
  private class TargetChoice(private val lastTarget: Long?) {
    private var nearest: Long? = null
    private var nearestDistance = Long.MAX_VALUE
    private var lastTargetDistance: Long? = null

    fun offer(candidate: Long, distance: Long) {
      if (candidate == lastTarget) lastTargetDistance = distance
      if (nearest == null || distance < nearestDistance) {
        nearest = candidate
        nearestDistance = distance
      }
    }

    fun pick(): Long? {
      val lastDistance = lastTargetDistance ?: return nearest

      return if (lastDistance - nearestDistance <= SWITCH_LEAD) lastTarget else nearest
    }
  }

  private companion object {
    /** How many tiles nearer than its target another foe has to be before a creature turns on it. */
    const val SWITCH_LEAD = 2L

    /** How much farther than it sees a wild creature smells a Stench. */
    const val STENCH_REACH_FACTOR = 2

    /** Farther than it looks out for players, or a hunter would seldom find anything. */
    const val PREY_SIGHT_RADIUS = 40L
  }
}
