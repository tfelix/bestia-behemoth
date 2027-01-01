package net.bestia.zone.ai.ecs

import net.bestia.zone.item.ammo.QuiverAmmoSupply
import net.bestia.zone.item.care.BagCare
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.ai.core.action.Action
import net.bestia.zone.ai.core.action.Posture
import net.bestia.zone.ai.core.behavior.BtContext
import net.bestia.zone.ai.core.behavior.Status
import net.bestia.zone.ai.core.planner.EffectWriteBack
import net.bestia.zone.battle.attack.AttackExecutionService
import net.bestia.zone.casting.AiSkillCaster
import net.bestia.zone.config.WorldRulesConfig
import net.bestia.zone.battle.ecs.damage.IncomingDamage
import net.bestia.zone.battle.ecs.skill.Casting
import net.bestia.zone.battle.ecs.skill.Channel
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.entity.ecs.Animation
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.battle.ecs.status.Mana
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.TickBuckets
import net.bestia.zone.ecs.core.World
import net.bestia.zone.movement.ecs.Path
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.travel.JourneyService
import org.springframework.stereotype.Component as SpringComponent
import net.bestia.zone.ai.domain.AiDomainRuntime

/**
 * Final stage of the AI pipeline: tick the behaviour tree of the plan step currently being carried out.
 * Leaves mutate `Path`, cast skills and so on, which is how an AI decision becomes visible to players.
 *
 * ### Effects are applied on observed success, not at plan time
 *
 * When a step's tree reports SUCCESS, *that* is when the action's effects are written back to memory —
 * one action at a time, cascaded by each key's scope. This is the correction of a real defect in the old
 * plan executor, which folded a whole plan's effects into the blackboard the moment the plan was made.
 * That made an agent believe everything it had merely decided to do: simulating `walkTo(spot)` wrote the
 * spot straight into its idea of its own position, so it believed it had teleported. Now a belief is only
 * recorded once the world has actually been made to match it, and observation keys are never written back
 * at all (see `StateKey.observed`).
 *
 * FAILURE clears the plan so the think stage replans on its next turn, or tries another goal once it keeps failing; RUNNING simply continues next tick.
 *
 * ### Posture is derived, never latched
 *
 * The same pass keeps the `Animation` component in step with what the creature is *currently* doing — see
 * [updatePosture]. Doing it here rather than inside the leaves is what makes it correct: a plan step can end
 * without its behaviour tree ever being ticked again (a sleeping mob that gets bitten has its plan replaced
 * outright), so a leaf that switched an animation on when it started would have nobody to switch it off.
 */
@SpringComponent
class AiActSystem(
  private val sharedMemory: SharedMemoryService,
  private val zoneConfig: WorldRulesConfig,
  private val throttle: AiThrottle,
  runtimes: List<AiDomainRuntime>,
  private val metrics: AiMetrics = AiMetrics(),
  private val turns: AiTurns = AiTurns(),
) : System {
  override val phase = Phase.AI
  override val after = setOf(AiThinkSystem::class)

  override val reads: ComponentClassSet = setOf(
    Position::class, Dead::class, Channel::class, Listening::class
  ) + PlayerHold.READS + AiSkillCaster.READS + AttackExecutionService.READS + QuiverAmmoSupply.READS + runtimes.flatMap { it.reads }

  /**
   * Everything the behaviour trees can touch, directly or through the services their leaves hold.
   *
   * `Path` comes from locomotion, a journey's set from the travel leaf, the attack's own set from the basic-attack leaf, and `Mana`
   * from casting a skill, which reaches further than this system's own code does. Naming them is what keeps this out of the same scheduler
   * wave as the movement and combat systems that consume them — the previous declaration listed only
   * `Path` and put the AI in a wave with everything it feeds.
   *
   * Skill execution can reach further still (status effects, outgoing messages). Those are not component
   * writes this system can meaningfully claim, and skills are cast on the tick thread
   * by the same route a player's are, so the boundary is drawn at the components above.
   */
  override val writes: ComponentClassSet = setOf(
    AiAgent::class,
    Path::class,
    IncomingDamage::class,
    Health::class,
    Mana::class,
    Animation::class,
  ) + AiSkillCaster.WRITES + AttackExecutionService.WRITES + QuiverAmmoSupply.WRITES + JourneyService.WRITES + BagCare.WRITES +
    runtimes.flatMap { it.writes }

  override fun update(world: World, deltaTime: Float) {
    val worldBoard = sharedMemory.worldBoard()

    val tick = world.tickCount

    turns.query(world).each { id ->
      val agent = get<AiAgent>()

      // First: an agent with nothing due - a waiting leaf, or a lower tier between its turns - costs a compare.
      if (tick < agent.nextActTick) return@each
      if (!world.has(id, Position::class)) return@each

      // Same belt-and-braces pairing with the think stage as the PlayerHold check below, for the
      // same reason: a step adopted on the tick before the creature died must not still be carried out
      // by its corpse.
      if (world.has(id, Dead::class)) return@each

      // Belt and braces alongside the same check in the think stage: think drops the plan of a held entity, but
      // a plan adopted on the tick before the player took it must not get one more step executed underneath
      // the player's hands.
      if (PlayerHold.isHeld(world, id)) return@each

      // Casting is all it does until the bar is full or broken off: a step now would walk or swing it out of the cast.
      if (world.has(id, Casting::class) || world.has(id, Channel::class)) return@each

      if (world.has(id, Listening::class)) return@each

      val action = agent.currentAction()
      // Before the two early returns: an agent that has just run out of plan is standing about doing nothing,
      // and that is exactly when its posture has to stop saying otherwise. Only a plan change can change it.
      if (agent.postureStale) {
        updatePosture(world, id, action)
        agent.postureStale = false
      }

      // Nothing to carry out until the think stage adopts a plan, which resets the act tick.
      val node = agent.currentActionNode
      if (node == null || action == null) {
        agent.nextActTick = Long.MAX_VALUE
        return@each
      }

      // The time since the step was last ticked, so a timer counts what passed while it was left alone.
      val elapsed = if (agent.lastActTick < 0) deltaTime else (tick - agent.lastActTick) * deltaTime
      agent.lastActTick = tick

      val context = BtContext(
        world = world,
        entityId = id,
        memory = agent.memory,
        state = agent.planState,
        deltaTime = elapsed,
        currentTick = tick,
        tickRate = zoneConfig.tickRate,
      )

      val status = node.tick(context)
      when (status) {
        Status.SUCCESS -> {
          // The step really happened, so now — and only now — its effects become beliefs.
          EffectWriteBack.apply(
            before = agent.planState,
            after = action.applyTo(agent.planState),
            individual = agent.memory,
            team = agent.teamMemory,
            world = worldBoard,
          )

          agent.stepSucceeded()
          if (agent.advancePlan() == null) {
            LOG.trace { "Entity $id finished its plan" }
            metrics.act(AiMetrics.Act.PLAN_FINISHED)
            agent.clearPlan()
          } else {
            metrics.act(AiMetrics.Act.STEP_DONE)
          }
        }

        Status.FAILURE -> {
          LOG.trace { "Entity $id action '${action.name}' failed; clearing plan for replan" }
          metrics.act(AiMetrics.Act.FAILED)
          metrics.actionFailed(action.name)
          agent.stepFailed(untilTick = tick + AiThinkSystem.GOAL_RETRY_TICKS)
          agent.clearPlan()
        }

        Status.RUNNING -> {
          // keep executing the current action on its next turn
        }
      }

      // A finished or failed step has already reset the agent for the next one; a running one waits its turn.
      if (status == Status.RUNNING) {
        val nextTurn = TickBuckets.nextDue(tick, id, throttle.factorOf(agent).toLong())
        agent.nextActTick = maxOf(nextTurn, context.wakeAt ?: nextTurn)
      }
    }
  }

  /**
   * Points the entity's `Animation` at whatever it is doing right now.
   *
   * Lying down is the only thing this can say, because it is the only thing an observer could not work out
   * for itself: nothing about a sleeping creature's components distinguishes it from one standing still, so
   * it has to come from the current action's [Posture]. Walking used to be derived here from the entity's
   * `Path` and sent as its own kind, and the client had been playing its walk clip off its own movement
   * prediction the whole time - every frame it is moving - so the message was overwritten within a frame of
   * arriving. The walk is now the client's alone, and IDLE means "nothing overriding" rather than "stand
   * still".
   *
   * A no-op for anything without the component: mobs get one from the spawner, and an entity that has none
   * simply has no animation to drive.
   */
  private fun updatePosture(world: World, entityId: Long, action: Action?) {
    val animation = world.get(entityId, Animation::class) ?: return
    // An emote is the player's, and EmoteSystem ends it; the AI would otherwise stand the entity up on its next act.
    if (animation.isEmoting) return

    animation.currentAnimation = when (action?.posture) {
      Posture.SLEEPING -> Animation.AnimationKind.SLEEP
      else -> Animation.AnimationKind.IDLE
    }
  }

  companion object {
    private val LOG = KotlinLogging.logger { }
  }
}
