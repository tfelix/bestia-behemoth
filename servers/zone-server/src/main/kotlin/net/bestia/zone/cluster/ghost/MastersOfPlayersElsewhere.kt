package net.bestia.zone.cluster.ghost

import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.session.PlayersElsewhere
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/**
 * A player that drives a bestia on another node than its master: that node gets a copy of the master. What the
 * bestia does is judged by its master's skills, party, guild and bag, and those are read from the entity.
 */
@Component
class MastersOfPlayersElsewhere(
  private val elsewhere: PlayersElsewhere,
) : ShownAfar {

  override fun each(world: World, found: (id: EntityId, nodeId: Int) -> Unit) {
    world.query(Master::class, Account::class).each { id ->
      val accountId = get<Account>().accountId
      val playsOn = elsewhere.nodeOf(accountId) ?: return@each
      if (elsewhere.masterOf(accountId) == get<Master>().masterId) found(id, playsOn)
    }
  }
}
