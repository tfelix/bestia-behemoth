package net.bestia.zone.faction.temple

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.bnet.proto.OperationErrorProto.OpError
import net.bestia.zone.battle.ecs.status.CombatStats
import net.bestia.zone.battle.ecs.status.Health
import net.bestia.zone.battle.status.CombatValues
import net.bestia.zone.economy.CoinPayments
import net.bestia.zone.ecs.core.World
import net.bestia.zone.entity.GameMetrics.CoinSource
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.faction.deed.DeedSite
import net.bestia.zone.faction.deed.DeedTallies
import net.bestia.zone.faction.deed.FactionDeed
import net.bestia.zone.faction.deed.FactionDeeds
import net.bestia.zone.faction.influence.FactionInfluence
import net.bestia.zone.faction.warzone.WarZones
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.identity.ecs.FactionAffiliation
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.townsfolk.knowledge.Knowledge
import net.bestia.zone.townsfolk.rumour.RumourKind
import net.bestia.zone.townsfolk.rumour.RumourService
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * A standing temple is fortified with its members' coins and besieged by its rivals (factions.md#fortify-and-destroy).
 * Tick thread only.
 */
@Component
class TempleSiege(
  private val temples: TempleRegistry,
  private val sites: TempleSites,
  private val npcs: TempleNpcs,
  private val guards: TempleGuards,
  private val bindings: TempleBindings,
  private val deeds: FactionDeeds,
  private val tallies: DeedTallies,
  private val influence: FactionInfluence,
  private val warZones: WarZones,
  private val rumours: RumourService,
  private val coins: CoinPayments,
  private val jobs: AsyncJobExecutor,
  private val config: FactionConfig,
) {

  /** What the next fortification step costs; null when the temple is fortified to the top. */
  fun nextStepCoins(siteStructureId: Long): Long? {
    val defense = temples.of(siteStructureId)?.defense ?: return null
    if (defense.isMaxed) {
      return null
    }

    return config.temples.stepCoinsPerLevel * (defense.level + 1)
  }

  /** A member pays one step of fortification; a new level raises the temple's health and defense at once. */
  fun fortify(world: World, memberId: EntityId, templeId: EntityId): OpError? {
    val marker = world.get(templeId, StandingTemple::class) ?: return OpError.REQUEST_REFUSED
    val temple = temples.of(marker.siteStructureId) ?: return OpError.REQUEST_REFUSED
    if (world.get(memberId, FactionMembership::class)?.faction != temple.faction) {
      return OpError.FACTION_NOT_SWORN
    }
    val cost = nextStepCoins(temple.siteStructureId) ?: return OpError.REQUEST_REFUSED
    val masterId = world.get(memberId, Master::class)?.masterId ?: return OpError.REQUEST_REFUSED
    if (!coins.pay(world, memberId, masterId, cost, CoinSource.TEMPLE)) {
      return OpError.TEMPLE_CANNOT_AFFORD_STEP
    }

    val fortified = temple.copy(defense = temple.defense.advanced(1))
    temples.put(fortified)
    if (fortified.defense.level > temple.defense.level) {
      harden(world, templeId, fortified)
    }
    return null
  }

  /** A rival struck the temple: the fight around it is a war zone. */
  fun struck(templeAt: Vec3L) {
    warZones.attackedAt(templeAt)
  }

  fun recordHp(siteStructureId: Long, hp: Int) {
    val temple = temples.of(siteStructureId) ?: return
    if (temple.hp != hp) {
      temples.put(temple.copy(hp = hp))
    }
  }

  /**
   * The temple fell: its people and guards leave, and nobody gets up there any more. A member of another Order who struck the last blow earns the deed; the
   * temple's Order loses the influence the temple gave it, and the townsfolk talk.
   */
  fun razed(world: World, siteStructureId: Long, breaker: EntityId?) {
    val temple = temples.of(siteStructureId) ?: return
    temples.remove(temple)
    npcs.dismiss(world, siteStructureId)
    guards.dismiss(world, siteStructureId)
    bindings.release(siteStructureId)
    if (temple.citadel) {
      sites.skillListsOfOrder(world, temple)
    }

    val breakersOrder = breaker?.let { FactionAffiliation.factionOf(world, it) }
    if (breaker != null && breakersOrder != null && breakersOrder != temple.faction) {
      deeds.record(world, breaker, FactionDeed.TEMPLE_RAZED, temple.provinceIndex, DeedSite("temple:$siteStructureId", temple.at))
    }
    jobs.submit(temple.faction) {
      tallies.dropTempleDeeds(temple.faction, temple.provinceIndex)
      influence.refresh()
    }
    rumours.post(
      RumourKind.TEMPLE_RAZED, temple.at.x, temple.at.y, RUMOUR_STRENGTH,
      slots = mapOf(ORDER_SLOT to Knowledge.Slot.Name(temple.faction.label)),
    )
    LOG.info { "The temple of ${temple.faction} at ${temple.at} was razed, the last blow by $breakersOrder" }
  }

  /** The new maximum comes on top of the missing health: a fortification heals nothing. */
  private fun harden(world: World, templeId: EntityId, temple: Temple) {
    val health = world.get(templeId, Health::class) ?: return
    val missing = health.max - health.current
    health.max = sites.maxHpOf(temple)
    health.current = (health.max - missing).coerceAtLeast(1)
    world.get(templeId, CombatStats::class)?.values = CombatValues.ofStructure(sites.defenseOf(temple))
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
    const val ORDER_SLOT = "order"
    const val RUMOUR_STRENGTH = 0.9
  }
}
