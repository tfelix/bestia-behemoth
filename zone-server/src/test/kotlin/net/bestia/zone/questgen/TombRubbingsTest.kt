package net.bestia.zone.questgen

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.bestia.zone.item.container.InventoryService
import net.bestia.zone.quest.QuestStageDoneEvent
import net.bestia.zone.questgen.ending.TombRubbings
import net.bestia.zone.questgen.persistence.StoredQuestPlan
import net.bestia.zone.questgen.persistence.StoredQuestPlanRepository
import kotlin.test.Test

class TombRubbingsTest {

  private val plans = mockk<StoredQuestPlanRepository> {
    every { findByQuestId(QUEST) } returns StoredQuestPlan(houseClaimPlan())
  }
  private val inventory = mockk<InventoryService>(relaxed = true)
  private val rubbings = TombRubbings(plans, inventory, QuestgenConfig())

  @Test
  fun `a member who rubbed the founder's tomb takes the rubbing away`() {
    rubbings.onStageDone(QuestStageDoneEvent(QUEST, MASTER, stage = 1, wasLast = false))

    verify { inventory.addItem(MASTER, "tomb_rubbing", 1) }
  }

  @Test
  fun `hearing of the house gives nothing to carry`() {
    rubbings.onStageDone(QuestStageDoneEvent(QUEST, MASTER, stage = 0, wasLast = false))

    verify(exactly = 0) { inventory.addItem(any(), any(), any()) }
  }

  private companion object {
    const val QUEST = 12L
    const val MASTER = 3L
  }
}
