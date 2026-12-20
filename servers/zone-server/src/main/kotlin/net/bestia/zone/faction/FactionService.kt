package net.bestia.zone.faction

import net.bestia.zone.cluster.ghost.ChangeForOwner
import net.bestia.zone.cluster.ghost.ComponentDue
import net.bestia.worldgen.core.Faction
import net.bestia.zone.battle.ecs.level.Level
import net.bestia.zone.casting.plagiarism.SkillListPush
import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration

/** Swears masters to an Order and frees them again. Tick thread only, like every world write. */
@Service
class FactionService(
  private val config: FactionConfig,
  private val clock: Clock = Clock.systemUTC(),
  private val skillLists: SkillListPush? = null,
) {

  enum class Refusal {
    ALREADY_SWORN,
    STILL_UNSWORN,
    LEVEL_TOO_LOW,
  }

  fun factionOf(world: World, master: EntityId): Faction? {
    return membershipOf(world, master).faction
  }

  fun refusalToSwear(world: World, master: EntityId): Refusal? {
    val membership = membershipOf(world, master)
    val level = world.get(master, Level::class)?.level ?: 1

    return when {
      membership.isSworn -> Refusal.ALREADY_SWORN
      !membership.mayPetition(clock.instant()) -> Refusal.STILL_UNSWORN
      level < config.minSwearLevel -> Refusal.LEVEL_TOO_LOW
      else -> null
    }
  }

  fun swear(world: World, master: EntityId, faction: Faction): Refusal? {
    refusalToSwear(world, master)?.let { return it }

    val sworn = FactionMembership(faction = faction, swornAt = clock.instant())
    world.add(master, sworn)
    ComponentDue.owe(world, master, sworn)
    // An Order's rites come and go with the oath, see FactionSkillGrant.
    skillLists?.push(world, master)
    return null
  }

  /** No Order takes the master back before [unswornFor] has passed. False if it was not sworn. */
  fun leave(world: World, master: EntityId, unswornFor: Duration): Boolean {
    if (!membershipOf(world, master).isSworn) {
      return false
    }

    val unsworn = FactionMembership(unswornUntil = clock.instant().plus(unswornFor))
    world.add(master, unsworn)
    ComponentDue.owe(world, master, unsworn)
    skillLists?.push(world, master)
    return true
  }

  /** 0 for an unsworn master. */
  fun rankOf(world: World, master: EntityId): Int {
    val membership = membershipOf(world, master)

    return if (membership.isSworn) config.rankFor(membership.rankPoints) else 0
  }

  fun addRankPoints(world: World, master: EntityId, points: Long) {
    setRankPoints(world, master, membershipOf(world, master).rankPoints + points)
  }

  /** Only a sworn master has rank points. A new rank brings new rank skills. */
  fun setRankPoints(world: World, master: EntityId, points: Long) {
    val membership = membershipOf(world, master)
    if (!membership.isSworn) {
      return
    }

    world.add(master, membership.copy(rankPoints = points))
    ChangeForOwner.owe(world, master, RankPointsGained(points - membership.rankPoints))
    if (config.rankFor(points) != config.rankFor(membership.rankPoints)) {
      skillLists?.push(world, master)
    }
  }

  private fun membershipOf(world: World, master: EntityId): FactionMembership {
    return world.get(master, FactionMembership::class) ?: FactionMembership()
  }
}
