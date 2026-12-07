package net.bestia.zone.questgen

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import net.bestia.zone.quest.QuestDraft
import net.bestia.zone.quest.QuestReward
import net.bestia.zone.quest.QuestService
import net.bestia.zone.questgen.offer.QuestOffers
import net.bestia.zone.questgen.persistence.StoredQuestPlan
import net.bestia.zone.questgen.persistence.StoredQuestPlanRepository
import net.bestia.zone.workexp.FightingTimeExp
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class QuestOffersRewardTest {

  private val stored = StoredQuestPlan(carryNewsPlan(from = 4, to = 6, rumourId = 12)).apply {
    state = StoredQuestPlan.State.OFFERED
  }
  private val plans = mockk<StoredQuestPlanRepository> { every { findLocked(PLAN) } returns stored }
  private val draft = slot<QuestDraft>()
  private val quests = mockk<QuestService>(relaxed = true) {
    every { create(capture(draft)) } returns mockk(relaxed = true)
    every { accept(any(), any()) } returns null
  }
  private val config = QuestgenConfig()

  private val offers = QuestOffers(plans, quests, mockk(relaxed = true), mockk(relaxed = true), config, mockk(relaxed = true))

  @Test
  fun `a quest of the world shows the experience its ending pays`() {
    offers.accept(MASTER, PLAN)

    val expected = FightingTimeExp().expFor(stored.plan.suggestedLevel, config.expFightingSeconds, config.expMaxLevelShare)
    assertEquals(listOf(QuestReward(QuestReward.Kind.EXP, expected.toLong())), draft.captured.rewards)
  }

  private companion object {
    const val PLAN = 30L
    const val MASTER = 9L
  }
}
