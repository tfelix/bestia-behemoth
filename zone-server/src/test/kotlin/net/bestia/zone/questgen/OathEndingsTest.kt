package net.bestia.zone.questgen

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.worldgen.core.Actor
import net.bestia.worldgen.core.ActorType
import net.bestia.worldgen.core.EventKind
import net.bestia.zone.account.persistence.Master
import net.bestia.zone.account.persistence.MasterRepository
import net.bestia.zone.chronicle.LivingChronicle
import net.bestia.zone.quest.QuestService
import net.bestia.zone.quest.QuestStageDoneEvent
import net.bestia.zone.questgen.ending.OathEndings
import net.bestia.zone.questgen.persistence.StoredQuestPlan
import net.bestia.zone.questgen.persistence.StoredQuestPlanRepository
import org.junit.jupiter.api.Test
import java.util.Optional

class OathEndingsTest {

  private val plans = mockk<StoredQuestPlanRepository> {
    every { findByQuestId(QUEST) } returns StoredQuestPlan(vengeancePlan(avenger = 4, slain = 5, slayer = 6))
  }
  private var choices = listOf("avenge")
  private val quests = mockk<QuestService> { every { choicesOf(AYLA, QUEST) } answers { choices } }
  private val masters = mockk<MasterRepository> {
    every { findById(AYLA) } returns Optional.of(mockk<Master> { every { name } returns "Ayla" })
  }
  private val chronicle = mockk<LivingChronicle>(relaxed = true)

  private val endings = OathEndings(plans, quests, masters, chronicle)

  @Test
  fun `the master who struck down the shade avenged the oath`() {
    endings.onStageDone(QuestStageDoneEvent(QUEST, AYLA, stage = 2, wasLast = true))

    verify { chronicle.record(EventKind.VENGEANCE_FULFILLED, OATH, by = LivingChronicle.Doer(AYLA, "Ayla")) }
  }

  @Test
  fun `the master who laid offerings let it go`() {
    choices = listOf("forgive")

    endings.onStageDone(QuestStageDoneEvent(QUEST, AYLA, stage = 2, wasLast = true))

    verify { chronicle.record(EventKind.VENGEANCE_FORGIVEN, OATH, by = LivingChronicle.Doer(AYLA, "Ayla")) }
  }

  @Test
  fun `a step on the way settles nothing`() {
    endings.onStageDone(QuestStageDoneEvent(QUEST, AYLA, stage = 0, wasLast = false))

    verify(exactly = 0) { chronicle.record(any(), any(), any(), any()) }
  }

  private companion object {
    const val QUEST = 7L
    const val AYLA = 9L
    val OATH = listOf(Actor(ActorType.FIGURE, 4), Actor(ActorType.FIGURE, 5))
  }
}
