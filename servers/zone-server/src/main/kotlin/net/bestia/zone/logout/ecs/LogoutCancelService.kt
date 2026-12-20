package net.bestia.zone.logout.ecs

import net.bestia.zone.identity.ecs.Account
import net.bestia.zone.ecs.core.World
import net.bestia.zone.util.EntityId
import org.springframework.stereotype.Service

/**
 * Single entry point for cancelling a pending logout. Removing the [LogoutIntent] component is what
 * both stops the countdown and notifies the client (via the generic component-removed message), so
 * every "the player did something" cancel path funnels through here. No-op when nothing is pending.
 */
@Service
class LogoutCancelService(
  private val elsewhere: LogoutElsewhere,
) {

  fun cancelLogout(world: World, entityId: EntityId) {
    // The copy of a master of another node shows its countdown. Only that node can stop it.
    if (world.isGhost(entityId)) {
      val accountId = world.get(entityId, Account::class)?.accountId ?: return
      if (world.has(entityId, LogoutIntent::class)) elsewhere.cancel(world, entityId, accountId)
      return
    }

    world.remove(entityId, LogoutIntent::class)
  }
}
