package net.bestia.zone.wanderer.talk

import net.bestia.zone.townsfolk.conversation.ConversationNode
import net.bestia.zone.wanderer.CompanyState
import net.bestia.zone.wanderer.WandererFixture
import net.bestia.zone.wanderer.WandererPlanner.Destination
import net.bestia.zone.wanderer.persistence.Acquaintance
import net.bestia.zone.wanderer.persistence.StoredCompany.Phase
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WandererTalkTest {

  private val fixture = WandererFixture().also { it.standIn(it.townA) }
  private val acquaintance = Acquaintance(masterId = 7, characterId = "singer")

  @Test
  fun `a show offers every story and a riddle, and greets a stranger as one`() {
    val root = ask(WandererTopics.ROOT)!!

    assertEquals("WANDERER_SINGER_GREETING_1", root.speech.key)
    assertEquals(
      listOf("WANDERER_SINGER_STORY_OLD_ASK", "WANDERER_SINGER_STORY_NEW_ASK", "WANDERER_ASK_RIDDLE", "TALK_FAREWELL"),
      root.options.map { it.line.key },
    )
    assertEquals("WANDERER_SINGER_WELCOME_BACK_1", ask(WandererTopics.ROOT, isFirstMeeting = false)!!.speech.key)
    assertEquals("WANDERER_SINGER_STORY_NEW", ask(WandererTopics.story(1))!!.speech.key)
  }

  @Test
  fun `on the road it only says where it is going`() {
    val stored = fixture.companies.load("band")!!
    fixture.planner.setOut(stored, fixture.company, Destination(fixture.townB.at, 2), 0, 0)

    val root = ask(WandererTopics.ROOT, headingTo = "Karth")!!
    assertEquals("WANDERER_SINGER_ON_ROAD_1", root.speech.key)
    assertEquals(listOf("WANDERER_ASK_HEADING", "TALK_FAREWELL"), root.options.map { it.line.key })
    assertNotNull(ask(WandererTopics.HEADING, headingTo = "Karth")!!.speech.args["town"])
    assertNull(ask(WandererTopics.story(0)))
  }

  @Test
  fun `a riddle takes one try a day, also from a client that sends the answers by itself`() {
    assertEquals("WANDERER_SINGER_RIDDLE_ONE", ask(WandererTopics.RIDDLE, today = 10)!!.speech.key)

    assertEquals("WANDERER_SINGER_RIDDLE_ONE_WRONG_1", ask(WandererTopics.answer(0, 1), today = 10)!!.speech.key)
    assertEquals("WANDERER_SINGER_RIDDLE_ENOUGH_1", ask(WandererTopics.answer(0, 2), today = 10)!!.speech.key)
    assertEquals("WANDERER_SINGER_RIDDLE_ENOUGH_1", ask(WandererTopics.RIDDLE, today = 10)!!.speech.key)

    assertEquals("WANDERER_SINGER_RIDDLE_RIGHT_1", ask(WandererTopics.answer(0, 2), today = 11)!!.speech.key)
    assertEquals(setOf("ONE"), acquaintance.solvedRiddles())
  }

  @Test
  fun `a solved riddle is not posed again and the last one ends the offer`() {
    acquaintance.solve("ONE")
    assertEquals("WANDERER_SINGER_RIDDLE_TWO", ask(WandererTopics.RIDDLE, today = 10)!!.speech.key)
    assertNull(ask(WandererTopics.answer(0, 2), today = 10))

    acquaintance.solve("TWO")
    assertFalse(ask(WandererTopics.ROOT)!!.options.any { it.topicId == WandererTopics.RIDDLE })
  }

  @Test
  fun `those left after a death only mourn`() {
    fixture.companies.change("band") {
      it.phase = Phase.BROKEN_UP
      true
    }

    val root = ask(WandererTopics.ROOT)!!
    assertEquals("WANDERER_SINGER_MOURNING_1", root.speech.key)
    assertEquals(1, root.options.size)
  }

  @Test
  fun `a topic nobody offered gets no answer`() {
    assertTrue(listOf(4, 1_099, 10_009, 99_999, -1).all { ask(it) == null })
  }

  private fun ask(topic: Int, today: Long = 1, isFirstMeeting: Boolean = true, headingTo: String? = null): ConversationNode? {
    val state: CompanyState = fixture.state()
    return WandererTalk(fixture.singer, state, acquaintance, today, isFirstMeeting, headingTo).answer(topic)
  }
}
