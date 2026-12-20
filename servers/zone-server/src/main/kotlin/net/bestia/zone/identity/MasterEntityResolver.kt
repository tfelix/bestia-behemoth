package net.bestia.zone.identity

import net.bestia.zone.ecs.core.World
import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.identity.ecs.OwnedBestia
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.session.NoActiveSessionException
import net.bestia.zone.util.AccountId
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Component

/** The master entity that answers for an entity: what it earns, and what it is blamed for. */
@Component
class MasterEntityResolver(
  private val sessions: ConnectionInfoService,
) {

  /**
   * A master is its own, and a bestia's is its owner's while the owner plays the master it belongs to. Null for
   * anything else.
   *
   * For the copy of another node's bestia it is the copy of its master, if this node holds one: read it, and
   * leave what changes it to `World.oweToOwner`.
   */
  fun masterEntityOf(world: World, entityId: EntityId): EntityId? {
    if (world.has(entityId, Master::class)) {
      return entityId
    }

    val accountId = world.get(entityId, Account::class)?.accountId ?: return null
    val ownedBestia = world.get(entityId, OwnedBestia::class) ?: return null
    if (!sessions.isPlaying(accountId, ownedBestia.masterId)) {
      return if (world.isGhost(entityId)) ghostOfMaster(world, ownedBestia.masterId) else null
    }

    // For a moment after the session came to this node, the copy of a master that stayed elsewhere is not here yet.
    return selectedMasterEntityOf(accountId)?.takeIf(world::isAlive)
  }

  /** The master entity [accountId] plays here, else the copy of the master it plays on another node, else null. */
  fun masterEntityOrGhostOf(world: World, accountId: AccountId): EntityId? {
    selectedMasterEntityOf(accountId)?.let { return it }

    return ghostMaster(world) { id -> world.get(id, Account::class)?.accountId == accountId }
  }

  private fun ghostOfMaster(world: World, masterId: Long): EntityId? {
    return ghostMaster(world) { id -> world.get(id, Master::class)?.masterId == masterId }
  }

  /** A scan over the masters, so only for what is rare: a kill, a first blow. */
  private fun ghostMaster(world: World, isIt: (EntityId) -> Boolean): EntityId? {
    var ghost: EntityId? = null
    world.queryWithGhosts(Master::class).each { id ->
      if (ghost == null && world.isGhost(id) && isIt(id)) ghost = id
    }

    return ghost
  }

  /** The entity of master [masterId] while somebody plays it, or null. */
  fun playedMasterEntityOf(masterId: Long): EntityId? {
    val accountId = sessions.activeMasters().entries.firstOrNull { it.value == masterId }?.key ?: return null

    return selectedMasterEntityOf(accountId)
  }

  fun selectedMasterEntityOf(accountId: AccountId): EntityId? {
    return try {
      sessions.getSelectedMasterEntityId(accountId)
    } catch (_: NoActiveSessionException) {
      null
    }
  }
}
