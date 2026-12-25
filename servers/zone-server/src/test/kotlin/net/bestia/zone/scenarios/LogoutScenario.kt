package net.bestia.zone.scenarios

import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.account.persistence.findByIdOrThrow
import net.bestia.zone.ai.ecs.PlayerControlled
import net.bestia.zone.aoi.ActivePlayerAOIService
import net.bestia.zone.control.net.SelectEntityCMSG
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.identity.ecs.ActivePlayer
import net.bestia.zone.master.net.SelectMasterCMSG
import net.bestia.zone.persistence.EntityEpoch
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.session.NoActiveSessionException
import net.bestia.zone.logout.ecs.LogoutIntentComponentSMSG
import net.bestia.zone.logout.net.RequestLogoutCMSG
import net.bestia.zone.control.net.MoveEntityCMSG
import net.bestia.zone.entity.VanishEntitySMSG
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired

/**
 * Exercises the delayed-logout flow end-to-end through the ECS: requesting a logout, the countdown
 * elapsing into a despawn (which the client sees as a vanish), and cancellation by player activity.
 *
 * The test profile shortens the logout window to keep the test fast; the tick loop is real, so timing is
 * genuine.
 */
class LogoutScenario : BestiaNoSocketScenario(autoClientConnect = false) {

  @Autowired
  private lateinit var connectionInfoService: ConnectionInfoService

  @Autowired
  private lateinit var playerAOIService: ActivePlayerAOIService

  @Autowired
  private lateinit var world: WorldView

  @Autowired
  private lateinit var masterRepository: MasterRepository

  @Test
  @Order(1)
  fun `requesting logout syncs a countdown then despawns the master and deactivates the session`() {
    clientPlayer1.connect(testData.account1.masterIds.first())
    val masterEntityId = connectionInfoService.getSelectedMasterEntityId(clientPlayer1.connectedPlayerId)
    clientPlayer1.clearMessages()

    clientPlayer1.sendMessage(RequestLogoutCMSG(clientPlayer1.connectedPlayerId))

    // The pending countdown is synced to the owner.
    await {
      val countdown = clientPlayer1.tryGetLastReceived(LogoutIntentComponentSMSG::class)
      assertEquals(masterEntityId, countdown?.entityId)
    }

    // Once it elapses the master vanishes for its owner...
    await {
      val vanish = clientPlayer1.receivedAny(VanishEntitySMSG::class) { it.entityId == masterEntityId }
      assert(vanish) { "expected the master entity to vanish for its owner" }
    }

    // ...and the session is deactivated so the player is back in master-select limbo.
    await {
      assertThrows<NoActiveSessionException> {
        connectionInfoService.getSelectedMasterEntityId(clientPlayer1.connectedPlayerId)
      }
    }
  }

  @Test
  @Order(2)
  fun `player activity cancels a pending logout`() {
    clientPlayer2.connect(testData.account2.masterIds.first())
    val masterEntityId = connectionInfoService.getSelectedMasterEntityId(clientPlayer2.connectedPlayerId)
    clientPlayer2.clearMessages()

    clientPlayer2.sendMessage(RequestLogoutCMSG(clientPlayer2.connectedPlayerId))
    await {
      assertEquals(masterEntityId, clientPlayer2.tryGetLastReceived(LogoutIntentComponentSMSG::class)?.entityId)
    }

    // An empty-path move ("stop where I stand") is exactly what the client's Cancel button sends.
    clientPlayer2.clearMessages()
    clientPlayer2.sendMessage(MoveEntityCMSG(clientPlayer2.connectedPlayerId, masterEntityId, emptyList()))

    // Cancellation is signalled by a LogoutIntentComponentSMSG with removed = true.
    await {
      val removed = clientPlayer2.tryGetLastReceived(LogoutIntentComponentSMSG::class)
      assertEquals(true, removed?.removed)
      assertEquals(masterEntityId, removed?.entityId)
    }

    // Well past the (shortened) window: the master must NOT have despawned and the session is intact.
    Thread.sleep(2000)
    assertNull(
      clientPlayer2.tryGetLastReceived(VanishEntitySMSG::class),
      "a cancelled logout must not despawn the master"
    )
    assertEquals(masterEntityId, connectionInfoService.getSelectedMasterEntityId(clientPlayer2.connectedPlayerId))
  }

  @Test
  @Order(3)
  fun `a logout while driving a bestia hands the bestia back to its own AI`() {
    val accountId = clientPlayer1.connectedPlayerId
    val masterId = testData.account1.masterIds.first()
    clientPlayer1.connect()
    clientPlayer1.sendMessage(SelectMasterCMSG(accountId, masterId))
    val bestia = connectionInfoService.getOwnedEntitiesByMaster(accountId, masterId).first().entityId
    clientPlayer1.sendMessage(SelectEntityCMSG(accountId, bestia))
    assertTrue(world.read { has(bestia, PlayerControlled::class) && has(bestia, ActivePlayer::class) })

    clientPlayer1.sendMessage(RequestLogoutCMSG(accountId))

    await { assertFalse(connectionInfoService.hasActiveSession(accountId)) }
    await {
      assertFalse(world.read { has(bestia, PlayerControlled::class) }, "nobody plays the bestia any more")
      assertFalse(world.read { has(bestia, ActivePlayer::class) }, "nobody watches the world from the bestia any more")
      assertNull(world.read { playerAOIService.positionOf(accountId) }, "a logged out player stands nowhere")
    }
    assertTrue(world.read { isAlive(bestia) }, "the bestia stays in the world")
  }

  /** The row refuses every save below its epoch, so a master that came back without it would never be saved again. */
  @Test
  @Order(4)
  fun `a master that once changed nodes logs in with the epoch of its row`() {
    val accountId = clientPlayer1.connectedPlayerId
    val masterId = testData.account1.masterIds.first()
    masterRepository.findByIdOrThrow(masterId).let {
      it.handoverEpoch = 3
      masterRepository.save(it)
    }

    clientPlayer1.connect()
    clientPlayer1.sendMessage(SelectMasterCMSG(accountId, masterId))

    val masterEntityId = connectionInfoService.getSelectedMasterEntityId(accountId)
    assertEquals(3L, world.read { EntityEpoch.of(this, masterEntityId) })
  }
}
