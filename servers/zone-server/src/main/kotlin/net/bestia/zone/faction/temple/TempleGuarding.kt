package net.bestia.zone.faction.temple

import net.bestia.worldgen.core.Faction
import net.bestia.zone.ai.perception.OrderGuarding
import net.bestia.zone.battle.ecs.damage.TakenDamage
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.faction.FactionConfig
import net.bestia.zone.honor.FactionRivalry
import net.bestia.zone.honor.WarZoneMap
import net.bestia.zone.identity.ecs.FactionAffiliation
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.identity.ecs.FactionOwned
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * Whom a temple's guards attack besides the wild that hunts on sight: whoever lately harmed the temple, its people or
 * a member near it, and the members of an opposing Order while a war zone is open where they stand.
 *
 * The offenders are found once per tick for all guards, from what the victims remember of who hit them.
 */
@Component
class TempleGuarding(
  private val temples: TempleRegistry,
  private val warZones: WarZoneMap,
  private val rivalry: FactionRivalry,
  private val config: FactionConfig,
) : OrderGuarding {

  override val reads: ComponentClassSet =
    setOf(TakenDamage::class, FactionOwned::class, FactionMembership::class, Position::class) + FactionAffiliation.READS

  private var offendersTick = -1L
  private val offendersByOrder = HashMap<Faction, Set<EntityId>>()

  override fun isOrderFoe(world: World, guard: EntityId, order: Faction, candidate: EntityId): Boolean {
    if (candidate in offendersOf(world, order)) {
      return true
    }
    val candidatesOrder = FactionAffiliation.factionOf(world, candidate) ?: return false
    val at = world.get(candidate, Position::class)?.toVec3L() ?: return false

    return rivalry.opposes(candidatesOrder, order) && warZones.covers(at)
  }

  private fun offendersOf(world: World, order: Faction): Set<EntityId> {
    if (offendersTick != world.tickCount) {
      offendersTick = world.tickCount
      offendersByOrder.clear()
    }

    return offendersByOrder.getOrPut(order) { findOffenders(world, order) }
  }

  private fun findOffenders(world: World, order: Faction): Set<EntityId> {
    val found = HashSet<EntityId>()
    world.query(TakenDamage::class, FactionOwned::class).each { _ ->
      if (get<FactionOwned>().faction == order) found += get<TakenDamage>().attackersWithin(OFFENCE_MS)
    }

    val temples = temples.all().filter { it.standing && it.faction == order }
    world.query(TakenDamage::class, FactionMembership::class, Position::class).each { _ ->
      val at = get<Position>().toVec3L()
      val isNearTemple = temples.any { it.at.distance(at) <= config.temples.guardRoamTiles }
      if (get<FactionMembership>().faction == order && isNearTemple) found += get<TakenDamage>().attackersWithin(OFFENCE_MS)
    }

    return found
  }

  private companion object {
    /** A guard remembers a blow for as long as a creature fights back after one. */
    const val OFFENCE_MS = 30_000L
  }
}
