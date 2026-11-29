package net.bestia.zone.scenarios

import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.casting.net.ActivateSkillCMSG
import net.bestia.zone.casting.sense.SenseKind
import net.bestia.zone.casting.sense.SenseMarksSMSG
import net.bestia.zone.chat.ChatSMSG
import net.bestia.zone.chat.ChatType
import net.bestia.zone.chat.net.ChatCMSG
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.identity.ecs.Master
import net.bestia.zone.master.skill.SkillListSMSG
import net.bestia.zone.movement.ecs.Position
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.skill.SkillId
import net.bestia.zone.skill.SkillIds
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.repository.findByIdOrNull
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A Chaos master who reaches rank 3 holds Scent the Wound and Rally, and its rally reaches the Order. */
class RankSkillScenario : BestiaNoSocketScenario(autoClientConnect = false) {

  @Autowired
  private lateinit var connectionInfoService: ConnectionInfoService

  @Autowired
  private lateinit var masterRepository: MasterRepository

  @Autowired
  private lateinit var skillIds: SkillIds

  @Autowired
  private lateinit var world: WorldView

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
  fun `rank 3 of Chaos unlocks Scent the Wound and Rally, and a rally shows where the caller stands`() {
    clientPlayer1.connect(testData.account1.masterIds.first())
    await { connectionInfoService.getSelectedMasterEntityId(clientPlayer1.connectedPlayerId) }
    command("/faction swear chaos")
    awaitAnswer("Sworn to the Order")

    command("/faction points 200")
    awaitAnswer("Sworn to the Order of Chaos")
    val scent = skillIds[SkillId.FACTION_SCENT_THE_WOUND]!!
    val rally = skillIds[SkillId.FACTION_RALLY]!!
    await {
      val skills = clientPlayer1.getLastReceived(SkillListSMSG::class).skills.filter { it.fromOrder }.map { it.skillId }
      assertTrue(skills.containsAll(listOf(scent, rally)), "rank skills are missing: $skills")
    }

    val master = connectionInfoService.getSelectedMasterEntityId(clientPlayer1.connectedPlayerId)
    val (at, name) = world.modify(master) { id -> get(id, Position::class)!!.toVec3L() to get(id, Master::class)!!.name }!!
    clientPlayer1.sendMessage(ActivateSkillCMSG(clientPlayer1.connectedPlayerId, rally, 1, at, master))

    await {
      val mark = clientPlayer1.tryGetLastReceived(SenseMarksSMSG::class)?.marks?.singleOrNull()
      assertEquals(SenseKind.RALLY to name, mark?.let { it.kind to it.label })
    }
  }

  private fun awaitAnswer(prefix: String) {
    await {
      val answer = clientPlayer1.tryGetLastReceived(ChatSMSG::class)?.text.orEmpty()
      assert(answer.startsWith(prefix)) { "unexpected answer: $answer" }
    }
  }

  private fun command(text: String) {
    clientPlayer1.sendMessage(ChatCMSG(playerId = clientPlayer1.connectedPlayerId, type = ChatType.COMMAND, text = text))
  }
}
