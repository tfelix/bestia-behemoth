package net.bestia.zone.scenarios

import net.bestia.worldgen.core.Faction
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.chat.ChatSMSG
import net.bestia.zone.chat.ChatType
import net.bestia.zone.chat.net.ChatCMSG
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.faction.deed.CovenantWeeks
import net.bestia.zone.faction.deed.FactionDeed
import net.bestia.zone.faction.persistence.DeedTallyRepository
import net.bestia.zone.identity.ecs.FactionMembership
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.worldevent.rift.RiftSealedEvent
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.ApplicationEventPublisher
import org.springframework.data.repository.findByIdOrNull
import kotlin.test.assertEquals

/** A sworn member of Eternity seals a rift: the Order's tally and the master's rank both grow. */
class RiftSealDeedScenario : BestiaNoSocketScenario(autoClientConnect = false) {

  @Autowired
  private lateinit var connectionInfoService: ConnectionInfoService

  @Autowired
  private lateinit var masterRepository: MasterRepository

  @Autowired
  private lateinit var tallies: DeedTallyRepository

  @Autowired
  private lateinit var events: ApplicationEventPublisher

  @Autowired
  private lateinit var weeks: CovenantWeeks

  @Autowired
  private lateinit var world: WorldView

  private val masterId: Long
    get() {
      return testData.account1.masterIds.first()
    }

  @AfterAll
  fun leaveTheOrder() {
    // The Spring context is shared with every other scenario: no master may stay sworn, in the world or the row.
    runCatching { command("/faction leave") }
    masterRepository.findByIdOrNull(masterId)?.let {
      it.faction = null
      it.factionSwornAt = null
      it.unswornUntil = null
      it.factionRankPoints = 0
      masterRepository.save(it)
    }
    tallies.deleteAll()
  }

  @Test
  fun `sealing a rift credits Eternity in its province and the sealer's rank`() {
    clientPlayer1.connect(masterId)
    await { connectionInfoService.getSelectedMasterEntityId(clientPlayer1.connectedPlayerId) }
    val sealer = connectionInfoService.getSelectedMasterEntityId(clientPlayer1.connectedPlayerId)
    command("/faction swear eternity")
    await {
      val answer = clientPlayer1.tryGetLastReceived(ChatSMSG::class)?.text.orEmpty()
      assert(answer.startsWith("Sworn to the Order of Eternity")) { "unexpected answer: $answer" }
    }

    events.publishEvent(RiftSealedEvent(riftId = 1, provinceIndex = PROVINCE, sealerEntityId = sealer, at = null))

    await {
      val membership = world.modify(sealer) { id -> get(id, FactionMembership::class) }
      assertEquals(10, membership?.rankPoints)
    }
    await {
      val tally = tallies.findByDeedAndProvinceIndexAndWeek(FactionDeed.RIFT_SEALED, PROVINCE, weeks.current())
      assertEquals(Faction.ETERNITY to 10L, tally?.let { it.faction to it.points })
    }
  }

  private fun command(text: String) {
    clientPlayer1.sendMessage(ChatCMSG(playerId = clientPlayer1.connectedPlayerId, type = ChatType.COMMAND, text = text))
  }

  private companion object {
    const val PROVINCE = 5
  }
}
