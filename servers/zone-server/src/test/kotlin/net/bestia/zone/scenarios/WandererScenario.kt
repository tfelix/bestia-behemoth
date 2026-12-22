package net.bestia.zone.scenarios

import net.bestia.zone.battle.ecs.damage.TakenDamage
import net.bestia.zone.chat.ChatSMSG
import net.bestia.zone.chat.ChatType
import net.bestia.zone.chat.net.ChatCMSG
import net.bestia.zone.ecs.core.WorldView
import net.bestia.zone.entity.ecs.Dead
import net.bestia.zone.session.ConnectionInfoService
import net.bestia.zone.townsfolk.conversation.ConversationSMSG
import net.bestia.zone.townsfolk.net.ConversationChoiceCMSG
import net.bestia.zone.townsfolk.net.InteractCMSG
import net.bestia.zone.util.EntityId
import net.bestia.zone.wanderer.Companies
import net.bestia.zone.wanderer.WandererCatalogue
import net.bestia.zone.wanderer.WandererKeys
import net.bestia.zone.wanderer.WandererPlanner
import net.bestia.zone.wanderer.WandererWipe
import net.bestia.zone.wanderer.ecs.Wanderer
import net.bestia.zone.wanderer.persistence.StoredCompany.Phase
import net.bestia.zone.wanderer.talk.WandererTopics
import net.bestia.zone.world.time.BestiaClock
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The professor from a game master's call to his death, against the real world, database and tick. */
class WandererScenario : BestiaNoSocketScenario() {

  @Autowired
  private lateinit var connections: ConnectionInfoService

  @Autowired
  private lateinit var world: WorldView

  @Autowired
  private lateinit var catalogue: WandererCatalogue

  @Autowired
  private lateinit var planner: WandererPlanner

  @Autowired
  private lateinit var companies: Companies

  @Autowired
  private lateinit var clock: BestiaClock

  @Autowired
  private lateinit var wipe: WandererWipe

  @AfterAll
  fun bringEverybodyBack() {
    // The Spring context is shared with every other scenario.
    wipe.wipe()
    companies.refresh()
  }

  @Test
  @Order(1)
  fun `a placed company has a body, talks and remembers`() {
    planner.runAt(clock.now().absoluteSecond)
    assertNotNull(companies.stateOf(PROFESSOR), "the planner found him a first town")

    command("/wanderer place $PROFESSOR")
    var body: EntityId? = null
    await {
      body = professor()
      assertNotNull(body)
    }

    clientPlayer2.sendMessage(InteractCMSG(clientPlayer2.connectedPlayerId, body!!))
    assertSays("WANDERER_PROFESSOR_GREETING_")

    choose(body!!, WandererTopics.RIDDLE)
    assertSays("WANDERER_PROFESSOR_RIDDLE_")
    val posed = clientPlayer2.getLastReceived(ConversationSMSG::class).node.speech.key
    val riddles = catalogue.character(PROFESSOR)!!.riddles
    val index = riddles.indexOfFirst { WandererKeys.riddle(PROFESSOR, it.id) == posed }
    choose(body!!, WandererTopics.answer(index, riddles[index].right))
    assertSays("WANDERER_PROFESSOR_RIDDLE_RIGHT_")
    choose(body!!, WandererTopics.RIDDLE)
    assertSays("WANDERER_PROFESSOR_RIDDLE_ENOUGH_")
  }

  @Test
  @Order(2)
  fun `a game master sees him and may set a date in real time`() {
    command("/wanderer date $PROFESSOR 2020-01-01 20:00")
    await { assertTrue(isTold { "has passed" in it }) }

    command("/wanderer")
    await { assertTrue(isTold { it.startsWith("$PROFESSOR: in ") }) }
  }

  @Test
  @Order(3)
  fun `killed in a fight he is gone from the world`() {
    val killer = connections.getSelectedMasterEntityId(clientPlayer2.connectedPlayerId)
    world.modify(professor()!!) { id ->
      add(id, TakenDamage().also { it.addDamage(killer, 1_000) })
      add(id, Dead())
    }

    await {
      assertNull(professor())
      assertEquals(Phase.BROKEN_UP, companies.load(PROFESSOR)?.phase)
    }

    command("/wanderer place $PROFESSOR")
    await { assertTrue(isTold { "broke up" in it }) }
    assertFalse(companies.stateOf(PROFESSOR)!!.isAbout)
  }

  private fun professor(): EntityId? {
    return world.read {
      var found: EntityId? = null
      each(Wanderer::class) { id, wanderer -> if (wanderer.characterId == PROFESSOR) found = id }
      found
    }
  }

  private fun choose(body: EntityId, topic: Int) {
    clientPlayer2.clearMessages()
    clientPlayer2.sendMessage(ConversationChoiceCMSG(clientPlayer2.connectedPlayerId, body, topic))
  }

  private fun assertSays(line: String) {
    await { assertTrue(clientPlayer2.getLastReceived(ConversationSMSG::class).node.speech.key.startsWith(line)) }
  }

  private fun isTold(predicate: (String) -> Boolean): Boolean {
    return clientPlayer2.receivedAny(ChatSMSG::class) { predicate(it.text) }
  }

  private fun command(text: String) {
    clientPlayer2.sendMessage(ChatCMSG(playerId = clientPlayer2.connectedPlayerId, type = ChatType.COMMAND, text = text))
  }

  private companion object {
    const val PROFESSOR = "professor"
  }
}
