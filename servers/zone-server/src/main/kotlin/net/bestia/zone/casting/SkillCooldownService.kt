package net.bestia.zone.casting

import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.casting.ecs.SkillCooldowns
import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.message.OutMessageProcessor
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Service
import java.time.Clock

/**
 * Keeps a caster from using a skill again before its cooldown has passed. Checked when a cast starts and again
 * when it resolves, because a channelled cast and a second activation can overlap.
 *
 * The length comes from the cast's [SkillLevelCost], not from the catalogue row, since a skill may recover
 * faster at a higher level, and shortened by the caster's cooldown recovery. The owner's client is told how long,
 * so its hotbar counts the same span down.
 */
@Service
class SkillCooldownService(
  private val clock: Clock = Clock.systemUTC(),
  private val messages: OutMessageProcessor? = null,
) {

  fun isReady(world: World, casterId: EntityId, skillId: Long): Boolean {
    val cooldowns = world.get(casterId, SkillCooldowns::class) ?: return true

    return cooldowns.isReady(skillId, clock.millis())
  }

  fun start(world: World, casterId: EntityId, skillId: Long, seconds: Float) {
    if (seconds <= 0f) {
      return
    }

    val cooldowns = world.get(casterId, SkillCooldowns::class)
      ?: world.add(casterId, SkillCooldowns())
    val recoveryPercent = world.get(casterId, CombatStats::class)?.values?.cooldownRecoveryPercent ?: 0
    val remainingMillis = (seconds * MILLIS_PER_SECOND * PERCENT / (PERCENT + recoveryPercent)).toLong()
    cooldowns.start(skillId, clock.millis() + remainingMillis)

    // A wild creature has no player to tell.
    val accountId = world.get(casterId, Account::class)?.accountId ?: return
    messages?.sendToPlayer(accountId, SkillCooldownSMSG(casterId, skillId, remainingMillis))
  }

  /** What is still cooling down, for a client that has just loaded and knows of none. */
  fun tellOwner(world: World, casterId: EntityId) {
    val accountId = world.get(casterId, Account::class)?.accountId ?: return
    val now = clock.millis()

    world.get(casterId, SkillCooldowns::class)?.pendingAt(now)?.forEach { (skillId, readyAt) ->
      messages?.sendToPlayer(accountId, SkillCooldownSMSG(casterId, skillId, readyAt - now))
    }
  }

  /** Keeps [casterId]'s AI from starting another cast bar for [seconds]. */
  fun pauseCasts(world: World, casterId: EntityId, seconds: Float) {
    val cooldowns = world.get(casterId, SkillCooldowns::class)
      ?: world.add(casterId, SkillCooldowns())
    cooldowns.nextCastAtMillis = clock.millis() + (seconds * MILLIS_PER_SECOND).toLong()
  }

  fun mayStartCast(world: World, casterId: EntityId): Boolean {
    val cooldowns = world.get(casterId, SkillCooldowns::class) ?: return true

    return clock.millis() >= cooldowns.nextCastAtMillis
  }

  private companion object {
    const val MILLIS_PER_SECOND = 1000f
    const val PERCENT = 100f
  }
}
