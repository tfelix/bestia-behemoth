package net.bestia.zone.master

import io.github.oshai.kotlinlogging.KotlinLogging
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.logout.ecs.DisconnectProtection
import net.bestia.zone.logout.ecs.LogoutIntent
import net.bestia.zone.persistence.AsyncJobExecutor
import net.bestia.zone.persistence.PersistAndRemove
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.util.AccountId
import net.bestia.zone.util.EntityId
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Component

/** Puts a selected master into the world: picks up the body that still stands there, or has it spawned from its row. */
@Component
class MasterEntry(
  private val world: WorldView,
  private val masters: MasterRepository,
  private val freshMemberships: FreshMemberships,
  private val sessions: ConnectionInfoService,
  private val jobs: AsyncJobExecutor,
  private val spawner: MasterEntitySpawner,
) {

  /**
   * Off the tick and outside a transaction: it waits for the master's writes, and the row must be read after that.
   *
   * @return null when [accountId] does not own [masterId]
   */
  fun enter(accountId: AccountId, masterId: Long): EntityId? {
    val reattached = reattach(accountId, masterId)

    // Only now: a master on its way out queues its last save in the tick that removes it. A re-attached one waits
    // too, because the caller reads its bestias from the database.
    val isWritten = jobs.awaitPending(masterId)
    if (reattached != null) return reattached

    check(isWritten) { "Master $masterId is not loaded: its last save may still be on its way to the database" }

    return spawner.spawnMaster(accountId, masterId)
  }

  /**
   * Picks up a master whose logout or disconnect has not finished as it is. A reload from the database would roll
   * it back to its last save and revive it if it died since.
   */
  private fun reattach(accountId: AccountId, masterId: Long): EntityId? {
    val master = masters.findByIdOrNull(masterId)?.takeIf { it.account.id == accountId } ?: return null
    // A party or guild change made while the master was away was not applied to a body nobody played.
    val memberships = freshMemberships.of(masterId) ?: return null

    val reattached = world.modify(master.entityId) { id ->
      sessions.activateSession(accountId = accountId, masterId = masterId, masterEntityId = id)
      remove(id, LogoutIntent::class)
      remove(id, DisconnectProtection::class)
      remove(id, PersistAndRemove::class)
      memberships.putOn(this, id)
      id
    }
    if (reattached != null) {
      LOG.info { "Re-attached account $accountId to master $masterId, still in the world as $reattached" }
    }

    return reattached
  }

  private companion object {
    val LOG = KotlinLogging.logger { }
  }
}
