package net.bestia.zone.wanderer.ecs

import net.bestia.zone.battle.ecs.damage.PlayerDeathSystem
import net.bestia.zone.battle.ecs.damage.TakenDamage
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.honor.HonorAct
import net.bestia.zone.honor.HonorService
import net.bestia.zone.honor.OrderNpcKillReporter
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.spawn.ecs.DeathSystem
import net.bestia.zone.wanderer.CompanyLosses
import net.bestia.zone.navigation.route.GroundRoute
import org.springframework.stereotype.Component

/**
 * Breaks up the company of a character killed in a fight, and charges the killer as for a townsperson. Cold and
 * heat kill nobody for good: such a character is back once nobody is near.
 *
 * Before [DeathSystem], which removes the body and with it who it was.
 */
@Component
class WandererDeathSystem(
  private val losses: CompanyLosses,
  private val honor: HonorService,
  private val masters: MasterEntityResolver,
) : System {
  override val phase = Phase.DEATH
  override val after = setOf(PlayerDeathSystem::class, OrderNpcKillReporter::class)
  override val before = setOf(DeathSystem::class)

  override val reads: ComponentClassSet =
    setOf(Dead::class, TakenDamage::class, Wanderer::class, Position::class) + HonorService.READS
  override val writes: ComponentClassSet = HonorService.WRITES

  override fun update(world: World, deltaTime: Float) {
    world.query(Dead::class, Wanderer::class, Position::class).each { victim ->
      val damage = world.get(victim, TakenDamage::class)
      if (damage?.topSource() == null) return@each

      val wanderer = get<Wanderer>()
      val at = get<Position>()
      losses.killed(wanderer.companyId, wanderer.characterId, GroundRoute.Point(at.x, at.y))

      val killerAccount = damage.topAccount(world) ?: return@each
      val killer = masters.masterEntityOrGhostOf(world, killerAccount) ?: return@each
      val killerAt = world.get(killer, Position::class)?.toVec3L() ?: return@each
      honor.record(world, HonorAct.KILL_NPC, killer, killerAt)
    }
  }
}
