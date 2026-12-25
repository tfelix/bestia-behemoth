package net.bestia.zone.scenarios

import net.bestia.zone.master.net.GetSelfCMSG
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.message.SelfSMSG
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class ListAvailableBestiaScenarios : BestiaNoSocketScenario() {

  @Autowired
  private lateinit var connectionInfoService: ConnectionInfoService

  @Test
  fun `getting self lists the owned bestias in slot order with the slot count`() {
    val accountId = clientPlayer1.connectedPlayerId
    val owned = connectionInfoService.getOwnedEntitiesByMaster(accountId, connectionInfoService.getMasterId(accountId))
    val playerBestiaIdByEntity = owned.associate { it.entityId to it.playerBestiaId }

    clientPlayer1.clearMessages()
    clientPlayer1.sendMessage(GetSelfCMSG(accountId))

    await {
      val self = assertNotNull(clientPlayer1.tryGetLastReceived(SelfSMSG::class))

      assertEquals(4, self.bestiaSlotCount, "the configured base slots, the account has bought none")
      val listedPlayerBestiaIds = self.availableBestias.map { playerBestiaIdByEntity.getValue(it.entityId) }
      assertEquals(2, listedPlayerBestiaIds.size)
      assertEquals(listedPlayerBestiaIds.sorted(), listedPlayerBestiaIds)
    }
  }
}
