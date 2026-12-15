package net.bestia.zone.scenarios

import net.bestia.worldgen.core.Faction
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.chat.ChatSMSG
import net.bestia.zone.chat.ChatType
import net.bestia.zone.chat.net.ChatCMSG
import net.bestia.zone.faction.covenant.FactionStandingSMSG
import net.bestia.zone.faction.net.RequestFactionStandingCMSG
import net.bestia.zone.session.ConnectionInfoService
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.repository.findByIdOrNull
import kotlin.test.assertEquals

/** The Order window asks for its master's rank and the three Covenant bars. */
class OrderWindowScenario : BestiaNoSocketScenario(autoClientConnect = false) {

  @Autowired
  private lateinit var connectionInfoService: ConnectionInfoService

  @Autowired
  private lateinit var masterRepository: MasterRepository

  @AfterAll
  fun cleanUp() {
    // The Spring context is shared with every other scenario: no master may stay sworn.
    runCatching { command("/faction leave") }
    masterRepository.findByIdOrNull(testData.account1.masterIds.first())?.let {
      it.faction = null
      it.factionSwornAt = null
      it.unswornUntil = null
      it.factionRankPoints = 0
      masterRepository.save(it)
    }
  }

  @Test
  fun `a member of rank 2 sees its rank, the points the next one needs and all three bars`() {
    clientPlayer1.connect(testData.account1.masterIds.first())
    await { connectionInfoService.getSelectedMasterEntityId(clientPlayer1.connectedPlayerId) }
    command("/faction swear circle")
    command("/faction points 60")
    await {
      val answer = clientPlayer1.tryGetLastReceived(ChatSMSG::class)?.text.orEmpty()
      assert(answer.contains("rank 2")) { "unexpected answer: $answer" }
    }

    clientPlayer1.sendMessage(RequestFactionStandingCMSG(clientPlayer1.connectedPlayerId))

    await {
      val standing = clientPlayer1.tryGetLastReceived(FactionStandingSMSG::class)
      assertEquals(listOf(Faction.CIRCLE, 2, 60L, 200L), listOf(standing?.faction, standing?.rank, standing?.rankPoints, standing?.nextRankPoints))
      assertEquals(Faction.entries, standing?.week?.bars?.map { it.faction })
    }
  }

  private fun command(text: String) {
    clientPlayer1.sendMessage(ChatCMSG(playerId = clientPlayer1.connectedPlayerId, type = ChatType.COMMAND, text = text))
  }
}
