package net.bestia.zone.master

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.cluster.ghost.GhostMirror
import net.bestia.zone.cluster.handoff.MasterHolders
import net.bestia.zone.cluster.handoff.SessionSwitch
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.util.AccountId
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Component

/**
 * A player selects a master that still stands in the world of another node: it left a moment ago, or it
 * logged in through a node that does not own the master's ground. The player then plays it there. Loading
 * it here from the database would put the same master into the world twice.
 */
@Component
class MasterOnAnotherNode(
  private val masters: MasterRepository,
  private val world: WorldView,
  private val holders: MasterHolders,
  private val sessionSwitch: SessionSwitch,
  private val mirror: GhostMirror,
) {

  /**
   * Off the tick; waits for the other nodes.
   *
   * @return true when another node plays the master now. On false the caller loads it here.
   */
  fun playThere(accountId: AccountId, masterId: Long): Boolean {
    val master = masters.findByIdOrNull(masterId)?.takeIf { it.account.id == accountId } ?: return false
    val entityId = master.entityId
    if (world.read { isAlive(entityId) && !isGhost(entityId) }) return false

    val holder = holders.ask(accountId, masterId, entityId).join()
    if (holder != null && sessionSwitch.playOn(holder, accountId, masterId, entityId).join()) {
      LOG.info { "Account $accountId plays master $masterId on node $holder, where it still stands" }
      return true
    }

    // No node simulates it, so a copy of it here is out of date and stands in the way of the master itself.
    world.modify(entityId) { mirror.drop(this, it) }

    return false
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
