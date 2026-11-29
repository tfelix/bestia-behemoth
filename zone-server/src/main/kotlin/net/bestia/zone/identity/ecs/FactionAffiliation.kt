package net.bestia.zone.identity.ecs

import net.bestia.worldgen.core.Faction
import net.bestia.zone.ecs.core.ComponentClassSet
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.AccountId
import net.bestia.zone.util.EntityId

/** Which Order an entity acts for: a master's own, or for a bestia the Order of the master that owns it. */
object FactionAffiliation {

  val READS: ComponentClassSet = setOf(FactionMembership::class, Account::class)

  fun factionOf(world: World, entityId: EntityId): Faction? {
    world.get(entityId, FactionMembership::class)?.let { return it.faction }
    val accountId = world.get(entityId, Account::class)?.accountId ?: return null

    return factionOfAccount(world, accountId)
  }

  /** The Order of the master in the world that [accountId] plays. */
  fun factionOfAccount(world: World, accountId: AccountId): Faction? {
    var faction: Faction? = null
    world.query(FactionMembership::class, Account::class).each { _ ->
      if (get<Account>().accountId == accountId) faction = get<FactionMembership>().faction
    }

    return faction
  }
}
