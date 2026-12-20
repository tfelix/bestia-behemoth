package net.bestia.zone.honor

import net.bestia.zone.battle.ecs.damage.PlayerDeathSystem
import net.bestia.zone.battle.ecs.damage.TakenDamage
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.identity.ecs.FactionOwned
import net.bestia.zone.identity.ecs.OrderNpc
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.spawn.ecs.DeathSystem
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * Charges whoever killed an Order's priest or other temple servant as for any townsperson, unless a sworn member of
 * an opposing Order did it inside a war zone (see the War Zone on the PvP page).
 *
 * Before [DeathSystem], which removes the body and with it whose it was.
 */
@Component
class OrderNpcKillReporter(
  private val honor: HonorService,
  private val masters: MasterEntityResolver,
  private val rivalry: FactionRivalry,
  private val warZones: WarZoneMap,
) : System {
  override val phase = Phase.DEATH
  override val after = setOf(PlayerDeathSystem::class, NpcKillReporter::class, BuildingDamageHonorSystem::class)
  override val before = setOf(DeathSystem::class)

  override val reads: ComponentClassSet =
    setOf(Dead::class, TakenDamage::class, OrderNpc::class, FactionOwned::class, FactionMembership::class, Position::class) +
      HonorService.READS
  override val writes: ComponentClassSet = HonorService.WRITES

  override fun update(world: World, deltaTime: Float) {
    world.query(Dead::class, OrderNpc::class).each { victim ->
      val killerAccount = world.get(victim, TakenDamage::class)?.topAccount(world) ?: return@each
      val killer = masters.masterEntityOrGhostOf(world, killerAccount) ?: return@each
      if (isRivalAtWar(world, killer, victim)) {
        return@each
      }
      val at = world.get(killer, Position::class)?.toVec3L() ?: return@each

      honor.record(world, HonorAct.KILL_NPC, killer, at)
    }
  }

  private fun isRivalAtWar(world: World, killer: EntityId, victim: EntityId): Boolean {
    val killersOrder = world.get(killer, FactionMembership::class)?.faction ?: return false
    val victimsOrder = world.get(victim, FactionOwned::class)?.faction ?: return false
    val at = world.get(victim, Position::class)?.toVec3L() ?: return false

    return rivalry.opposes(killersOrder, victimsOrder) && warZones.covers(at)
  }
}
