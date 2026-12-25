package net.bestia.zone.battle.ecs.damage

import net.bestia.zone.entity.GameMetrics
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.config.WorldRulesConfig
import net.bestia.zone.entity.ecs.EntityVisual
import net.bestia.zone.entity.ecs.VisualKind
import net.bestia.zone.gamelog.GameEvent
import net.bestia.zone.gamelog.GameEventKind
import net.bestia.zone.gamelog.GameLog
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.battle.StatusEffectService
import net.bestia.zone.battle.ecs.attack.AttackTarget
import net.bestia.zone.battle.ecs.exp.Exp
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.System
import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.ecs.core.World
import net.bestia.zone.movement.ecs.Path
import net.bestia.zone.util.EntityId
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Component as SpringComponent
import kotlin.math.floor
import net.bestia.zone.entity.ecs.Dead

/**
 * Charges a player-owned entity for its own death, once, and leaves the body lying there.
 *
 * In the death phase, after `ReceivedDamageSystem` has added [Dead], and before [net.bestia.zone.spawn.ecs.DeathSystem], which skips
 * player-owned entities entirely.
 *
 * [TakenDamage] and `InCombat` are deliberately left alone: the damage ledger stays readable while
 * the body is on the ground, and clearing it belongs to the respawn.
 */
@SpringComponent
class PlayerDeathSystem(
  private val zoneConfig: WorldRulesConfig,
  private val events: ApplicationEventPublisher,
  private val statusEffects: StatusEffectService,
  private val metrics: GameMetrics = GameMetrics(),
  private val gameLog: GameLog = GameLog.SILENT,
) : System {
  override val phase = Phase.DEATH

  override val reads: ComponentClassSet = setOf(
    Account::class, OwnedBestia::class, CombatStats::class, Master::class, TakenDamage::class, EntityVisual::class,
  )
  override val writes: ComponentClassSet = setOf(Dead::class, Exp::class, Path::class, AttackTarget::class)

  override fun update(world: World, deltaTime: Float) {
    world.query(Dead::class, Account::class).each { id ->
      val dead = get<Dead>()

      if (dead.resolved) {
        return@each
      }
      dead.resolved = true
      metrics.died(player = true)
      logDeath(world, id)

      world.get(id, OwnedBestia::class)?.let { owned ->
        val accountId = get<Account>().accountId
        events.publishEvent(
          OwnedBestiaDiedEvent(this@PlayerDeathSystem, accountId, owned.masterId, owned.playerBestiaId, dead.lostForGood)
        )
      }

      // A burn that went on would kill the body again at its save point, at a second penalty. Between two ticks,
      // because the script of an effect may touch any component.
      world.post { if (isAlive(id)) statusEffects.cleanse(this, id) }

      // Whatever it was walking towards, it is not going there.
      world.remove(id, Path::class)

      // Nor is it still fighting. AttackSystem gives up on a dead attacker anyway; dropped here too so a
      // revived body does not resume a fight its owner has long stopped watching.
      world.remove(id, AttackTarget::class)

      val exp = world.get(id, Exp::class) ?: return@each
      // The Ember Phoenix's essence: reborn as it was.
      if (world.get(id, CombatStats::class)?.values?.keepsExpOnDeath == true) return@each
      // Floored, so an almost-empty EXP bar forfeits nothing rather than going negative.
      val lost = floor(exp.value * zoneConfig.deathExpLossFraction).toInt()
      exp.value -= lost

      LOG.debug { "Entity $id died and forfeited $lost EXP, ${exp.value} left" }
    }
  }

  private fun logDeath(world: World, id: EntityId) {
    val masterId = world.get(id, Master::class)?.masterId ?: return
    gameLog.record(GameEvent(GameEventKind.DEATH, masterId, subject = killerOf(world, id)))
  }

  /** The species of the bestia that struck last, or [GameEventKind.BY_PLAYER], or [GameEventKind.BY_WORLD]. */
  private fun killerOf(world: World, id: EntityId): String {
    val attacker = world.get(id, TakenDamage::class)?.mostRecentAttacker(KILLING_BLOW_MS) ?: return GameEventKind.BY_WORLD
    if (world.has(attacker, Account::class)) return GameEventKind.BY_PLAYER

    return world.get(attacker, EntityVisual::class)?.takeIf { it.kind == VisualKind.BESTIA }?.id?.toString()
      ?: GameEventKind.BY_WORLD
  }

  companion object {
    /** Whoever struck longer ago did not kill it: it drowned, starved or fell. */
    private const val KILLING_BLOW_MS = 10_000L

    private val LOG = KotlinLogging.logger { }
  }
}
