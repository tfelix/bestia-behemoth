package net.bestia.zone.ai.ecs

import net.bestia.zone.ai.core.state.CommonKeys
import net.bestia.zone.ai.domain.bestia.BestiaDomain
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.battle.ecs.effects.StatusEffects
import net.bestia.zone.battle.status.RemovalReason
import net.bestia.zone.battle.status.StatusEffectId
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.Schedule
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * Lets a creature that was led past its [Leash] break off the fight and walk home. On the way it notices nobody and
 * nothing can harm it, so nobody gets free hits at its back.
 */
@Component
class LeashSystem(private val statusEffects: StatusEffectService) : System {
  override val phase = Phase.AI
  override val after = setOf(AiDetailSystem::class)
  override val schedule: Schedule = Schedule.EverySeconds(0.5f)

  override val reads: ComponentClassSet = setOf(Position::class)
  override val writes: ComponentClassSet = setOf(Leash::class, AiAgent::class, StatusEffects::class)

  override fun update(world: World, deltaTime: Float) {
    world.query(Leash::class, AiAgent::class, Position::class).each { id ->
      val leash = get<Leash>()
      val agent = get<AiAgent>()
      val home = agent.memory.get(CommonKeys.HOME_POSITION) ?: return@each
      val distance = get<Position>().toVec3L().distance(home)
      val breakingOffFor = leash.breakingOffFor

      if (breakingOffFor == null) {
        if (distance > leash.tiles && agent.memory.get(CommonKeys.TARGET_ID) != null) breakOff(world, id, leash, agent)
        return@each
      }

      val nearHome = agent.memory.get(CommonKeys.WANDER_RADIUS) ?: BestiaDomain.DEFAULT_WANDER_RADIUS
      leash.breakingOffFor = breakingOffFor + deltaTime
      if (distance <= nearHome || breakingOffFor >= LONGEST_SECONDS) settle(world, id, leash, agent)
    }
  }

  private fun breakOff(world: World, id: EntityId, leash: Leash, agent: AiAgent) {
    leash.breakingOffFor = 0f
    agent.memory.set(BestiaDomain.BREAKING_OFF, true)
    statusEffects.applyEffect(world, id, StatusEffectId.INVULNERABLE, level = 1)
  }

  private fun settle(world: World, id: EntityId, leash: Leash, agent: AiAgent) {
    leash.breakingOffFor = null
    agent.memory.remove(BestiaDomain.BREAKING_OFF)
    statusEffects.removeEffect(world, id, StatusEffectId.INVULNERABLE.id, RemovalReason.EXPIRED)
  }

  private companion object {
    /** One that finds no way home must not stay out of reach for ever. */
    const val LONGEST_SECONDS = 60f
  }
}
