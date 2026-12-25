package net.bestia.zone.battle.ecs.attack

import net.bestia.zone.battle.attack.AttackExecutionService
import net.bestia.zone.battle.attack.AttackOutcome
import net.bestia.zone.battle.ecs.damage.IncomingDamage
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.battle.ecs.effects.AreaEffectSystem
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.Schedule
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component as SpringComponent

/**
 * Counts down every [AttackDelay] and swings for everything holding an [AttackTarget].
 *
 * Both passes live here because a mob has an attack delay without ever holding a standing order, so the
 * countdown cannot hang off the target query.
 *
 * In the combat phase: after `StatusValueRecalcSystem`, which rebuilds the `CombatStats` the delay is
 * derived from, after `RespawnSystem` so a body revived this tick does not swing on it, and before
 * `DeathSystem` - the deferred queue is FIFO and `World.addNow` rejects a dead entity, so [IncomingDamage]
 * enqueued after a destroy would throw out of `applyDeferred` and take the rest of the queue with it.
 */
@SpringComponent
class AttackSystem(
  private val attackExecutionService: AttackExecutionService,
) : System {
  override val phase = Phase.COMBAT
  override val after = setOf(AreaEffectSystem::class)

  override val schedule: Schedule = Schedule.EveryTick

  /**
   * The three prop components are `PropPromotionService`'s, read off a target being hit for the first time.
   * `PropSupportSystem`, `WorldObjectResidencySystem` and `ConstructionSystem` all write them.
   */
  override val reads: ComponentClassSet = attackExecutionService.reads

  /**
   * Includes what the swing writes to the *target* and what `PropPromotionService` adds to a prop being hit
   * for the first time, not just what this touches on the attacker. `SystemScheduler.conflicts()` looks at
   * nothing but these sets, and the store being mutated does not care whose entity it belongs to.
   */
  override val writes: ComponentClassSet = setOf(AttackTarget::class) + attackExecutionService.writes

  override fun update(world: World, deltaTime: Float) {
    world.query(AttackDelay::class).each { id ->
      val delay = get<AttackDelay>()
      delay.countDown(deltaTime + world.skippedTime)

      if (delay.isIdle) dropUnlessArmedAgain(world, id, delay)
    }

    world.query(AttackTarget::class).each { id ->
      val targetId = get<AttackTarget>().targetEntityId

      if (shouldGiveUp(world, id, targetId)) {
        // Deferred like any structural change mid-tick, so the order survives to the end of this tick and is
        // gone by the next - which is why it is safe to drop it from inside the query.
        world.remove(id, AttackTarget::class)
      }
    }
  }

  /** Asked once more at the end of the tick: a swing later in this tick arms the same instance again. */
  private fun dropUnlessArmedAgain(world: World, id: EntityId, delay: AttackDelay) {
    world.defer {
      if (delay.isIdle) world.remove(id, AttackDelay::class)
    }
  }

  private companion object {
    val GIVE_UP_ON = setOf(
      AttackOutcome.IMPOSSIBLE, AttackOutcome.REFUSED, AttackOutcome.OUT_OF_AMMO, AttackOutcome.CANNOT_FELL
    )
  }

  /**
   * A player-owned body stays alive in the ECS sense after it dies, so `isAlive` alone would keep an order
   * pointed at a corpse forever.
   */
  private fun shouldGiveUp(world: World, attackerId: Long, targetId: Long): Boolean {
    if (!world.isAlive(targetId) || world.has(targetId, Dead::class) || world.has(attackerId, Dead::class)) {
      return true
    }

    // Out of range and still on the attack delay both keep the order: the player asked for this target and
    // only they, or a death, may take it away.
    val outcome = attackExecutionService.attackWithHeldWeapon(world, attackerId, targetId)
    return outcome in GIVE_UP_ON
  }
}
