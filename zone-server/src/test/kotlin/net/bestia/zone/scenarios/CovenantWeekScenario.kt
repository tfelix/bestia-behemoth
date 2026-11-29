package net.bestia.zone.scenarios

import net.bestia.worldgen.core.Faction
import net.bestia.zone.chat.ChatSMSG
import net.bestia.zone.chat.ChatType
import net.bestia.zone.chat.net.ChatCMSG
import net.bestia.zone.faction.covenant.CovenantStanding
import net.bestia.zone.faction.deed.CovenantWeeks
import net.bestia.zone.faction.deed.FactionDeed
import net.bestia.zone.faction.persistence.CovenantWeekRepository
import net.bestia.zone.faction.persistence.DeedTally
import net.bestia.zone.faction.persistence.DeedTallyRepository
import net.bestia.zone.faction.persistence.WeekMember
import net.bestia.zone.faction.persistence.WeekMemberRepository
import net.bestia.zone.session.ConnectionInfoService
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import kotlin.test.assertEquals

/** A GM ends the Covenant week early: the week is scored for all three Orders and shown in the chat. */
class CovenantWeekScenario : BestiaNoSocketScenario(autoClientConnect = false) {

  @Autowired
  private lateinit var connectionInfoService: ConnectionInfoService

  @Autowired
  private lateinit var tallies: DeedTallyRepository

  @Autowired
  private lateinit var members: WeekMemberRepository

  @Autowired
  private lateinit var records: CovenantWeekRepository

  @Autowired
  private lateinit var weeks: CovenantWeeks

  @Autowired
  private lateinit var standing: CovenantStanding

  @AfterAll
  fun cleanUp() {
    // The Spring context is shared with every other scenario: no week result may grant anyone Ascendancy.
    tallies.deleteAll()
    members.deleteAll()
    records.deleteAll()
    standing.refresh(weeks.current())
  }

  @Test
  fun `ending the week scores each Order's deeds of that week`() {
    clientPlayer1.connect(testData.account1.masterIds.first())
    await { connectionInfoService.getSelectedMasterEntityId(clientPlayer1.connectedPlayerId) }
    val week = weeks.current()
    tallies.save(DeedTally(Faction.ETERNITY, FactionDeed.RIFT_SEALED, provinceIndex = 1, week = week, points = 30))
    members.save(WeekMember(week, Faction.ETERNITY, masterId = testData.account1.masterIds.first()))

    clientPlayer1.sendMessage(ChatCMSG(playerId = clientPlayer1.connectedPlayerId, type = ChatType.COMMAND, text = "/faction week"))

    await {
      val answer = clientPlayer1.tryGetLastReceived(ChatSMSG::class)?.text.orEmpty()
      assert(answer.startsWith("Covenant week $week:")) { "unexpected answer: $answer" }
    }
    val eternity = records.findByWeek(week).single { it.faction == Faction.ETERNITY }
    assertEquals(30L to 1, eternity.score to eternity.activeMembers)
    assertEquals(3, records.findByWeek(week).size)
  }
}
