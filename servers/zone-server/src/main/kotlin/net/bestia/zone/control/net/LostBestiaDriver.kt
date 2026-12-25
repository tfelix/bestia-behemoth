package net.bestia.zone.control.net

import jakarta.annotation.PostConstruct
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.session.NoActiveSessionException
import net.bestia.zone.util.AccountId
import org.springframework.stereotype.Component

/**
 * Puts a player whose driven bestia is gone back into their master, as if they had selected it. Without it nothing
 * is driven, so no terrain and no entity would reach the client any more.
 */
@Component
class LostBestiaDriver(
  private val sessions: ConnectionInfoService,
  private val selection: SelectEntityHandler,
  private val world: WorldView,
) {

  @PostConstruct
  fun listen() {
    sessions.onBackToMaster { accountId -> driveMaster(accountId) }
  }

  /** Posted, because the bestia is lost in the middle of a system and off the tick alike. */
  private fun driveMaster(accountId: AccountId) {
    world.post {
      val masterEntityId = try {
        sessions.getSelectedMasterEntityId(accountId)
      } catch (_: NoActiveSessionException) {
        return@post
      }
      if (sessions.getActiveEntityId(accountId) != masterEntityId) return@post

      selection.handle(this, SelectEntityCMSG(accountId, masterEntityId))
    }
  }
}
