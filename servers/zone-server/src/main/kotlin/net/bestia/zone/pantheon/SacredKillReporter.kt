package net.bestia.zone.pantheon

import net.bestia.zone.battle.ecs.damage.PlayerDeathSystem
import net.bestia.zone.battle.ecs.damage.TakenDamage
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.entity.ecs.EntityVisual
import net.bestia.zone.entity.ecs.VisualKind
import net.bestia.zone.honor.BuildingDamageHonorSystem
import net.bestia.zone.honor.HonorAct
import net.bestia.zone.honor.HonorService
import net.bestia.zone.honor.NpcKillReporter
import net.bestia.zone.honor.OrderNpcKillReporter
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.spawn.ecs.DeathSystem
import net.bestia.zone.wanderer.ecs.WandererDeathSystem
import net.bestia.zone.world.WorldService
import net.bestia.zone.world.settlement.SettlementSiteIndex
import org.springframework.stereotype.Component
import kotlin.math.roundToLong

/**
 * Charges whoever kills a town's sacred species near it. Unwitnessed on purpose: the wild keeps clear of towns, so
 * the herders who find the carcass are the ones who tell.
 *
 * Before [DeathSystem], which removes the body and with it what it was.
 */
@Component
class SacredKillReporter(
  private val honor: HonorService,
  private val masters: MasterEntityResolver,
  private val patrons: TownPatrons,
  private val sites: SettlementSiteIndex,
  private val worldService: WorldService,
) : System {
  override val phase = Phase.DEATH
  override val after = setOf(
    PlayerDeathSystem::class, NpcKillReporter::class, BuildingDamageHonorSystem::class, OrderNpcKillReporter::class,
    WandererDeathSystem::class,
  )
  override val before = setOf(DeathSystem::class)

  override val reads: ComponentClassSet =
    setOf(Dead::class, TakenDamage::class, EntityVisual::class, Account::class, Position::class) + HonorService.READS
  override val writes: ComponentClassSet = HonorService.WRITES

  override fun update(world: World, deltaTime: Float) {
    world.query(Dead::class, EntityVisual::class).each { victim ->
      val visual = get<EntityVisual>()
      if (visual.kind != VisualKind.BESTIA || world.has(victim, Account::class)) return@each

      val at = world.get(victim, Position::class)?.toVec3L() ?: return@each
      val reach = (NEAR_METRES / worldService.config.voxelSize).roundToLong()
      val towns = sites.coveringWithin(at.x, at.y, reach)
        .filter { patrons.of(it)?.sacredSpecies == visual.id }
      if (towns.isEmpty()) return@each

      val killerAccount = world.get(victim, TakenDamage::class)?.topAccount(world) ?: return@each
      val killer = masters.selectedMasterEntityOf(killerAccount) ?: return@each

      for (town in towns) {
        honor.recordWith(world, HonorAct.KILL_SACRED_BESTIA, killer, town)
      }
    }
  }

  companion object {
    /** How far past a town's edge its sacred beasts are still its own. */
    const val NEAR_METRES = 600.0
  }
}
