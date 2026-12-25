package net.bestia.zone.honor

import net.bestia.worldgen.core.Faction
import net.bestia.zone.battle.ecs.damage.PlayerDeathSystem
import net.bestia.zone.battle.ecs.damage.TakenDamage
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.battle.ecs.status.InCombat
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.Phase
import net.bestia.zone.ecs.core.System
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.ecs.PlayerStructureIdentity
import net.bestia.zone.entity.ecs.PropPose
import net.bestia.zone.entity.ecs.StaticVisual
import net.bestia.zone.honor.ecs.ChargedVandals
import net.bestia.zone.identity.MasterEntityResolver
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.identity.ecs.FactionOwned
import net.bestia.zone.identity.ecs.OrderNpc
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.identity.ecs.GuildOwned
import net.bestia.zone.spawn.ecs.DeathSystem
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * Charges [HonorAct.DAMAGE_BUILDING] to the master whose side has taken more than a tenth of a building's health:
 * a house of a town, a station somebody built, or an Order's temple. Once per attacker and building.
 *
 * [InCombat] narrows it to what was hit lately: the damage itself is remembered for as long as the building stands.
 *
 * In the death phase, after a struck temple has opened its war zone, so a rival's first blow is already inside it.
 */
@Component
class BuildingDamageHonorSystem(
  private val honor: HonorService,
  private val masters: MasterEntityResolver,
  private val rivalry: FactionRivalry,
  private val warZones: WarZoneMap,
) : System {
  override val phase = Phase.DEATH
  override val after = setOf(PlayerDeathSystem::class, NpcKillReporter::class)
  override val before = setOf(DeathSystem::class)

  override val reads: ComponentClassSet =
    setOf(
      InCombat::class, TakenDamage::class, Health::class, StaticVisual::class, PlayerStructureIdentity::class,
      GuildOwned::class, FactionOwned::class, FactionMembership::class, Position::class, PropPose::class, OrderNpc::class,
    ) + HonorService.READS
  override val writes: ComponentClassSet = setOf(ChargedVandals::class) + HonorService.WRITES

  override fun update(world: World, deltaTime: Float) {
    world.query(InCombat::class, TakenDamage::class, Health::class, StaticVisual::class).each { building ->
      if (get<StaticVisual>().kind.isBuilding) {
        chargeVandals(world, building, get<TakenDamage>(), get<Health>())
      }
    }
    world.query(InCombat::class, TakenDamage::class, Health::class, PlayerStructureIdentity::class).each { structure ->
      // Guilds with Approval fight over guild structures by the rules of the Strongholds; it is no vandalism.
      // A temple site is charged with the Order's own rule below.
      if (!world.has(structure, GuildOwned::class) && !world.has(structure, FactionOwned::class)) {
        chargeVandals(world, structure, get<TakenDamage>(), get<Health>())
      }
    }
    world.query(InCombat::class, TakenDamage::class, Health::class, FactionOwned::class).each { site ->
      // A temple's people are no building: killing one is charged by OrderNpcKillReporter.
      if (world.has(site, OrderNpc::class)) {
        return@each
      }
      val order = get<FactionOwned>().faction
      chargeVandals(world, site, get<TakenDamage>(), get<Health>()) { vandal -> isRivalAtWar(world, vandal, order, site) }
    }
  }

  private fun chargeVandals(
    world: World,
    building: EntityId,
    damage: TakenDamage,
    health: Health,
    mayBreak: (vandal: EntityId) -> Boolean = { false },
  ) {
    val threshold = health.max * DAMAGE_SHARE
    val vandals = damage.damageByAccount(world).filterValues { it > threshold }.keys
    if (vandals.isEmpty()) {
      return
    }

    val charged = world.get(building, ChargedVandals::class) ?: world.add(building, ChargedVandals())
    for (account in vandals - charged.accounts) {
      val vandal = masters.selectedMasterEntityOf(account) ?: continue
      if (mayBreak(vandal)) {
        continue
      }
      charged.accounts.add(account)

      val at = world.get(vandal, Position::class)?.toVec3L() ?: continue
      honor.record(world, HonorAct.DAMAGE_BUILDING, vandal, at)
    }
  }

  /** A sworn member of an opposing Order may break the Order's buildings inside a war zone, see the PvP page. */
  private fun isRivalAtWar(world: World, vandal: EntityId, order: Faction, site: EntityId): Boolean {
    val vandalOrder = world.get(vandal, FactionMembership::class)?.faction ?: return false
    val at = world.get(site, Position::class)?.toVec3L() ?: world.get(site, PropPose::class)?.position ?: return false

    return rivalry.opposes(vandalOrder, order) && warZones.covers(at)
  }

  private companion object {
    const val DAMAGE_SHARE = 0.1
  }
}
