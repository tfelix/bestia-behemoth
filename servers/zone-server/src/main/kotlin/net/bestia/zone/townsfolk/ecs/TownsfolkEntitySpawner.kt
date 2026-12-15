package net.bestia.zone.townsfolk.ecs

import net.bestia.zone.entity.ecs.WardProtected
import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.worldgen.pop.Kinship
import net.bestia.worldgen.pop.Member
import net.bestia.zone.ai.core.state.Blackboard
import net.bestia.zone.townsfolk.domain.TownsfolkDomain
import net.bestia.zone.ai.ecs.AiThrottleable
import net.bestia.zone.bestia.BestiaCatalogue
import net.bestia.zone.spawn.BestiaEntitySpawner
import net.bestia.zone.ecs.core.World
import net.bestia.zone.geometry.Vec3L
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Service

/**
 * Puts one household on the ground.
 *
 * A thin wrapper over [BestiaEntitySpawner] rather than a spawner of its own: a townsperson is an ordinary
 * mob with an ordinary AI agent, and everything that makes one different is either a fact in its memory or
 * one of two markers. Duplicating the spawn path to add two markers is how two spawners drift apart.
 *
 * Being hard to harm is not one of them: a ward stone protects the townsfolk of a home village as it protects
 * players, and anywhere else they can be killed, at a cost in honor.
 *
 * `persistent = false` is the point of the whole layer, for `AmbientSpawnerSystem`'s reason: a town's
 * population is regenerated from its seed whenever somebody comes near, so a database row per villager
 * would be a copy of something already derivable, and one that would go stale the moment the seed's
 * expansion changed.
 */
@Service
class TownsfolkEntitySpawner(
  private val placement: HouseholdPlacement,
  private val bestiaCatalogue: BestiaCatalogue,
  private val spawner: BestiaEntitySpawner,
  private val naming: TownsfolkNaming,
  private val guardLevels: GuardLevels,
) {

  /** @return the entities put down, or empty when the settlement has no such household to expand */
  fun spawnHousehold(world: World, settlement: Int, household: Int): List<EntityId> {
    val placed = placement.of(settlement, household) ?: return emptyList()

    return placed.residents.mapNotNull { member ->
      spawn(world, placed, member, placed.bedOf(member))
    }
  }

  /**
   * Puts one person back, at [at] rather than at their front door.
   *
   * How somebody comes out of a building: the entity that went in was destroyed, so this builds a new one
   * from the same three indices and the settlement's seed. Nothing was stored in between and nothing has
   * to be - which is what makes an empty town free.
   */
  fun emerge(world: World, identity: Long, at: Vec3L): EntityId? {
    val settlement = TownsfolkIdentity.settlementOf(identity)
    val household = TownsfolkIdentity.householdOf(identity)
    val placed = placement.of(settlement, household) ?: return null

    return spawn(world, placed, TownsfolkIdentity.memberOf(identity), at)
  }

  private fun spawn(
    world: World,
    placed: HouseholdPlacement.Placement,
    member: Int,
    at: Vec3L,
  ): EntityId? {
    val person = placed.household.members.getOrNull(member) ?: return null
    val occupation = placement.occupationFor(placed.household, person, placed.settlement)
    val identity = TownsfolkIdentity.of(placed.settlement, placed.household.index, member)

    val memory = Blackboard().apply {
      set(TownsfolkDomain.OCCUPATION, occupation, Blackboard.PERMANENT)
      set(TownsfolkDomain.HOME_BUILDING, placed.homeBuilding, Blackboard.PERMANENT)
      // Re-derived rather than carried, so somebody who walks out of a door keeps the timetable they
      // walked in with. See `HouseholdPlacement.dayOffsetOf`.
      set(
        TownsfolkDomain.DAY_OFFSET_MINUTES,
        placement.dayOffsetOf(placed.settlement, placed.household.index, member),
        Blackboard.PERMANENT,
      )
      placed.workplace?.let { set(TownsfolkDomain.WORK_POSITION, it, Blackboard.PERMANENT) }
    }

    // `homePosition` is their bed rather than [at]: somebody stepping out of a shop at noon still lives where
    // they live, and going home and going to bed both walk there.
    val id = spawner.spawnMob(
      world,
      bestiaId = bestiaCatalogue.byIdentifier(COMMONER).id,
      pos = at,
      // A guard has to matter to whoever it fights, so it is as strong as the wild around its town. Everybody
      // else is a commoner of the species' own level.
      level = if (occupation.holdsGround) guardLevels.levelIn(placed.settlement) else null,
      persistent = false,
      aiMemory = memory,
      homePosition = placed.bedOf(member),
      // In place of the species body every other mob gets: one commoner archetype stands in for the whole
      // town, so without this they would all be drawn and labelled as the same anonymous townsperson.
      visual = TownsfolkVisual(naming.nameOf(identity), bodyOf(person)),
    )

    // Applied at the end of the tick when this runs inside a system, exactly as `AmbientSpawnerSystem`
    // adds its own markers and for the same reason - `World.tick` holds `iterating` for the scheduler
    // pass. Harmless here: teardown is driven from the residency record rather than from the marker.
    world.add(id, Townsfolk(identity))
    world.add(id, WardProtected)
    world.add(id, AiThrottleable)

    LOG.trace { "Spawned ${occupation.id} ${TownsfolkIdentity.describe(identity)} as entity $id" }
    return id
  }

  /** The same test the rest of this package decides a child by - see `HouseholdPlacement.occupationFor`. */
  private fun bodyOf(person: Member): TownsfolkBody {
    return if (person.kinship == Kinship.CHILD) TownsfolkBody.CHILD else TownsfolkBody.ADULT
  }

  private companion object {
    const val COMMONER = "townsfolk_commoner"
    val LOG = KotlinLogging.logger { }
  }
}
